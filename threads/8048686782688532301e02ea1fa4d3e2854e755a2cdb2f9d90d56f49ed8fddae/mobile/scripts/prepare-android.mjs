#!/usr/bin/env node
/**
 * Prepares the generated Android project for a local native build.
 *
 * Run this after `expo prebuild` and before the first Gradle build:
 *
 *   npm run prebuild:android
 *   node scripts/prepare-android.mjs
 *   npm run build:apk
 *
 * What it does (Windows only for the ninja part):
 *
 * 1. Writes android/local.properties (sdk.dir), because `expo prebuild --clean`
 *    deletes the generated android/ directory.
 * 2. Gives the build a ninja that supports long paths. The CMake that ships with
 *    the Android SDK (3.22.1) bundles ninja 1.10, which fails here with
 *    "ninja: error: mkdir(...): No such file or directory" /
 *    "Filename longer than 260 characters": React Native's codegen mirrors
 *    absolute source paths under android/app/.cxx/..., and for this workspace
 *    that path is ~280 characters. Ninja 1.11+ handles those paths. The script
 *    copies the SDK's CMake into .android-tools/cmake, drops a current ninja.exe
 *    next to it and points cmake.dir at that copy, so the SDK itself is untouched.
 *
 * Nothing here changes what is shipped: it only affects how the native code is
 * compiled on a Windows development machine.
 */
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import https from "node:https";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const MOBILE_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const ANDROID_DIR = path.join(MOBILE_ROOT, "android");
const TOOLS_DIR = path.join(MOBILE_ROOT, ".android-tools");
const CMAKE_DIR = path.join(TOOLS_DIR, "cmake");
const NINJA_MIN_MINOR = 11;
const NINJA_VERSION = "1.12.1";
const NINJA_URL = `https://github.com/ninja-build/ninja/releases/download/v${NINJA_VERSION}/ninja-win.zip`;

function sdkDir() {
  const fromEnv = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT;
  if (fromEnv && fs.existsSync(fromEnv)) return path.resolve(fromEnv);
  const localProperties = path.join(ANDROID_DIR, "local.properties");
  if (fs.existsSync(localProperties)) {
    const match = /^sdk\.dir=(.*)$/m.exec(fs.readFileSync(localProperties, "utf8"));
    if (match && fs.existsSync(match[1].trim())) return match[1].trim();
  }
  const fallback = path.join(os.homedir(), "AppData", "Local", "Android", "Sdk");
  if (fs.existsSync(fallback)) return fallback;
  throw new Error("Android SDK not found. Set ANDROID_HOME to your SDK path.");
}

function writeLocalProperties(sdk, cmake) {
  fs.mkdirSync(ANDROID_DIR, { recursive: true });
  const lines = [`sdk.dir=${sdk.replace(/\\/g, "/")}`];
  if (cmake) lines.push(`cmake.dir=${cmake.replace(/\\/g, "/")}`);
  fs.writeFileSync(path.join(ANDROID_DIR, "local.properties"), `${lines.join("\n")}\n`);
  console.log(`local.properties: sdk.dir=${sdk}${cmake ? ` cmake.dir=${cmake}` : ""}`);
}

function download(url, destination) {
  return new Promise((resolve, reject) => {
    const file = fs.createWriteStream(destination);
    https
      .get(url, (response) => {
        if (response.statusCode && response.statusCode >= 300 && response.statusCode < 400 && response.headers.location) {
          file.close();
          download(response.headers.location, destination).then(resolve, reject);
          return;
        }
        if (response.statusCode !== 200) {
          reject(new Error(`Download failed: HTTP ${response.statusCode} for ${url}`));
          return;
        }
        response.pipe(file);
        file.on("finish", () => file.close(() => resolve()));
      })
      .on("error", reject);
  });
}

function ninjaVersion(ninja) {
  if (!fs.existsSync(ninja)) return null;
  try {
    return execFileSync(ninja, ["--version"], { encoding: "utf8" }).trim();
  } catch {
    return null;
  }
}

function supportsLongPaths(version) {
  if (!version) return false;
  const [major, minor] = version.split(".").map(Number);
  return major > 1 || (major === 1 && minor >= NINJA_MIN_MINOR);
}

async function ninjaOverride(sdk) {
  const sdkCmake = path.join(sdk, "cmake", "3.22.1");
  if (!fs.existsSync(sdkCmake)) {
    throw new Error(
      `CMake 3.22.1 is missing from the SDK (${sdkCmake}). Install it with:\n` +
        `  sdkmanager "cmake;3.22.1"`,
    );
  }
  const ninja = path.join(CMAKE_DIR, "bin", "ninja.exe");
  fs.mkdirSync(TOOLS_DIR, { recursive: true });
  if (!fs.existsSync(CMAKE_DIR)) {
    console.log("Copying SDK CMake to .android-tools/cmake ...");
    fs.cpSync(sdkCmake, CMAKE_DIR, { recursive: true });
  }
  // The copied SDK CMake brings ninja 1.10, which cannot handle this workspace's
  // long paths, so replace it whenever the version is too old.
  let version = ninjaVersion(ninja);
  if (!supportsLongPaths(version)) {
    const zip = path.join(TOOLS_DIR, "ninja.zip");
    console.log(`Replacing ninja ${version ?? "(missing)"} with ${NINJA_VERSION} ...`);
    await download(NINJA_URL, zip);
    // Git Bash ships GNU tar, which cannot read the zip release, so extract with
    // PowerShell (available on every supported Windows host).
    execFileSync(
      "powershell",
      ["-NoProfile", "-Command", `Expand-Archive -LiteralPath '${zip}' -DestinationPath '${path.join(CMAKE_DIR, "bin")}' -Force`],
      { stdio: "inherit" },
    );
    fs.rmSync(zip, { force: true });
    version = ninjaVersion(ninja);
  }
  if (!supportsLongPaths(version)) {
    throw new Error(`Expected ninja >= 1.${NINJA_MIN_MINOR}, found ${version ?? "none"}. Delete .android-tools/cmake and re-run.`);
  }
  console.log(`ninja ${version} ready at ${ninja}`);
  return CMAKE_DIR;
}

/**
 * Windows still refuses to open paths longer than 260 characters unless long
 * paths are enabled machine-wide. Ninja 1.12 cannot help there: it is clang
 * itself that cannot write the object file. React Native's codegen mirrors the
 * whole node_modules path under android/app/.cxx, so a deep checkout silently
 * breaks in the middle of the native build with
 * "clang++: error: no such file or directory: ...RNSStackHeaderSubviewShadowNode.cpp.o".
 * Check the longest mirrored path up front and say so before a 25-minute build.
 */
function warnAboutLongPaths() {
  const mirrored = MOBILE_ROOT.replace(/^([A-Za-z]):/, "$1_").split(/[\\/]+/);
  const longest = path.join(
    ANDROID_DIR, "app", ".cxx", "RelWithDebInfo", "12345678", "armeabi-v7a",
    "rnscreens_autolinked_build", "CMakeFiles", "react_codegen_rnscreens.dir",
    ...mirrored, "node_modules", "react-native-screens", "common", "cpp", "react",
    "renderer", "components", "rnscreens", "RNSStackHeaderSubviewShadowNode.cpp.o",
  );
  if (longest.length <= 259) return;
  console.warn(
    `\nWARNING: this checkout is too deep for a Windows native build.\n` +
      `  Longest generated object path: ${longest.length} characters (limit 259)\n` +
      `  ${longest}\n` +
      `  Move the project to a shorter path (for example C:\\arena) and re-run, or\n` +
      `  enable long paths in Windows. The Gradle build will fail without one of these.\n`,
  );
}

async function main() {
  const sdk = sdkDir();
  if (process.platform !== "win32") {
    writeLocalProperties(sdk);
    console.log("Non-Windows host: no ninja override needed.");
    return;
  }
  warnAboutLongPaths();
  const cmake = await ninjaOverride(sdk);
  writeLocalProperties(sdk, cmake);
}

main().catch((error) => {
  console.error(String(error.message ?? error));
  process.exit(1);
});
