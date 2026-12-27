import { useEffect, useState } from "react";
import { Alert, RefreshControl, StyleSheet, Text, View } from "react-native";
import { useRouter } from "expo-router";
import {
  Badge, Body, Button, Callout, Caption, Card, Divider, Heading, Input, Loading, Screen,
  SectionHeader, Segmented,
} from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { googleAvailability, googleUnavailableNote, isGoogleCancellation } from "@/lib/google-auth";
import { colors, font, spacing } from "@/lib/theme";
import type { Category, Profile } from "@/lib/types";
import { useApi } from "@/lib/use-api";

export default function SettingsScreen() {
  const router = useRouter();
  const { signOut, reload: reloadAuth, linkGoogle } = useAuth();
  const [googleConnected, setGoogleConnected] = useState<boolean | null>(null);
  const [googleBusy, setGoogleBusy] = useState(false);
  const google = googleAvailability();
  const googleNote = googleUnavailableNote(google);
  const profile = useApi<{ profile: Profile }>("/profile");
  const categories = useApi<{ categories: Category[] }>("/categories");

  const [displayName, setDisplayName] = useState("");
  const [targetRole, setTargetRole] = useState("");
  const [visibility, setVisibility] = useState<"public" | "private">("public");
  const [notifyQuests, setNotifyQuests] = useState(true);
  const [initialised, setInitialised] = useState(false);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  const [currentPassword, setCurrentPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [passwordBusy, setPasswordBusy] = useState(false);

  const [deleteOpen, setDeleteOpen] = useState(false);
  const [deletePassword, setDeletePassword] = useState("");
  const [deleteConfirm, setDeleteConfirm] = useState("");
  const [deleteBusy, setDeleteBusy] = useState(false);

  // Whether Google is connected decides whether the linking card is actionable.
  useEffect(() => {
    let active = true;
    (async () => {
      try {
        const session = await api.request<{ googleLinked?: boolean }>("/mobile/auth/session");
        if (active) setGoogleConnected(Boolean(session.googleLinked));
      } catch {
        if (active) setGoogleConnected(null);
      }
    })();
    return () => { active = false; };
  }, []);

  async function connectGoogle() {
    setGoogleBusy(true);
    setMessage("");
    setError("");
    try {
      const notice = await linkGoogle();
      setMessage(notice);
      setGoogleConnected(true);
    } catch (err) {
      if (isGoogleCancellation(err)) return;
      setError(errorMessage(err));
    } finally {
      setGoogleBusy(false);
    }
  }

  // Seed the form once from the server so editing does not fight re-fetches.
  useEffect(() => {
    if (!profile.data || initialised) return;
    const data = profile.data.profile;
    setDisplayName(data.displayName);
    setTargetRole(data.targetRole ?? "");
    setVisibility(data.leaderboardVisibility);
    setNotifyQuests(data.notifyQuests);
    setInitialised(true);
  }, [profile.data, initialised]);

  if (profile.loading && !profile.data) return <Screen><Loading label="Loading settings…" /></Screen>;

  async function save() {
    setSaving(true);
    setMessage("");
    setError("");
    try {
      const result = await api.request<{ message: string }>("/profile", {
        method: "PATCH",
        body: {
          displayName: displayName.trim(),
          targetRole: targetRole.trim(),
          leaderboardVisibility: visibility,
          notifyQuests,
        },
      });
      setMessage(result.message ?? "Settings saved.");
      await profile.reload();
      await reloadAuth();
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setSaving(false);
    }
  }

  async function changePassword() {
    setPasswordBusy(true);
    setMessage("");
    setError("");
    try {
      const result = await api.request<{ message: string }>("/auth/change-password", {
        method: "POST",
        body: { currentPassword, newPassword },
      });
      setMessage(`${result.message} This device stays signed in; other devices are signed out.`);
      setCurrentPassword("");
      setNewPassword("");
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setPasswordBusy(false);
    }
  }

  function confirmDelete() {
    Alert.alert(
      "Delete your account?",
      "This permanently deletes your account, practice history, XP, quests and achievements. It cannot be undone.",
      [
        { text: "Cancel", style: "cancel" },
        {
          text: "Delete",
          style: "destructive",
          onPress: async () => {
            setDeleteBusy(true);
            setError("");
            try {
              await api.request("/profile/account", {
                method: "DELETE",
                body: { password: deletePassword, confirm: deleteConfirm },
              });
              await signOut();
              router.replace("/login");
            } catch (err) {
              setError(errorMessage(err));
              setDeleteBusy(false);
            }
          },
        },
      ],
    );
  }

  return (
    <Screen refreshControl={
      <RefreshControl refreshing={profile.refreshing} onRefresh={profile.reload} tintColor={colors.violet2} />
    }>
      {message ? <Callout tone="mint">{message}</Callout> : null}
      {error ? <Callout tone="rose">{error}</Callout> : null}

      <Card style={{ gap: spacing.lg }}>
        <SectionHeader title="Profile" subtitle="These details appear on your account and the leaderboard" />
        <Input label="Display name" value={displayName} onChangeText={setDisplayName} autoCapitalize="words" maxLength={40} />
        <Input label="Target role" value={targetRole} onChangeText={setTargetRole} placeholder="Frontend developer" />
        <View style={{ gap: spacing.sm }}>
          <Text style={styles.label}>Leaderboard visibility</Text>
          <Segmented
            value={visibility}
            onChange={setVisibility}
            options={[
              { value: "public", label: "Public" },
              { value: "private", label: "Private" },
            ]}
          />
          <Caption>
            Private hides your display name and XP from public rankings. Your email is never shown either way.
          </Caption>
        </View>
        <Button label="Save profile" onPress={save} loading={saving} fullWidth />
      </Card>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Notifications" subtitle="In-app reminders only; no push or email delivery is configured" />
        <Button
          label={notifyQuests ? "Quest reminders: on" : "Quest reminders: off"}
          variant="secondary"
          onPress={() => setNotifyQuests((value) => !value)}
          fullWidth
        />
        <Caption>Email delivery is not configured in this build, so email notifications cannot be sent yet.</Caption>
      </Card>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Preferred categories" subtitle="Used for recommendations" />
        <View style={styles.chipRow}>
          {(categories.data?.categories ?? []).map((category) => {
            const selected = profile.data?.profile.preferredCategories.includes(category.slug) ?? false;
            return (
              <Badge key={category.id} tone={selected ? "violet" : "muted"}>{category.name}</Badge>
            );
          })}
        </View>
        <Caption>Update these from onboarding choices; recommendations follow your weakest practised category.</Caption>
      </Card>

      <Card style={{ gap: spacing.lg }}>
        <SectionHeader title="Password" subtitle="Changing it signs out your other devices" />
        <Input label="Current password" value={currentPassword} onChangeText={setCurrentPassword} secureTextEntry autoComplete="password" />
        <Input
          label="New password"
          value={newPassword}
          onChangeText={setNewPassword}
          secureTextEntry
          autoComplete="password"
          hint="8+ characters with at least one letter and one number."
        />
        <Button label="Change password" onPress={changePassword} loading={passwordBusy} disabled={!currentPassword || !newPassword} fullWidth />
      </Card>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Connected accounts" subtitle="Sign in to this same account with Google" />
        <View style={styles.accountRow}>
          <Body>Google</Body>
          <Badge tone={googleConnected ? "mint" : "muted"}>
            {googleConnected ? "Connected" : "Not connected"}
          </Badge>
        </View>
        {googleConnected ? (
          <Caption>
            Continue with Google lands in this account. Arena Pro stays tied to the Google Play
            subscription on this account, not to the Google login itself.
          </Caption>
        ) : (
          <>
            <Button
              label="Connect Google account"
              variant="secondary"
              onPress={() => void connectGoogle()}
              loading={googleBusy}
              disabled={google !== "ready"}
              fullWidth
            />
            {googleNote ? <Caption>{googleNote}</Caption> : null}
          </>
        )}
      </Card>

      <Card style={{ gap: spacing.md }}>
        <SectionHeader title="Account" subtitle={profile.data?.profile.email} />
        <Button label="Help and support" variant="secondary" onPress={() => router.push("/support")} fullWidth />
        <Button label="Privacy" variant="secondary" onPress={() => router.push("/privacy")} fullWidth />
        <Button label="Arena Pro" variant="secondary" onPress={() => router.push("/subscribe")} fullWidth />
        <Divider />
        <Button label="Sign out" variant="danger" onPress={() => void signOut().then(() => router.replace("/login"))} fullWidth />
      </Card>

      <Card tone="rose" style={{ gap: spacing.md }}>
        <SectionHeader title="Delete account" subtitle="Permanent and immediate" />
        <Body muted>
          Deleting removes your account, answers, sessions, XP, quests and achievements from the database.
          Sign back in requires a new registration.
        </Body>
        <Button label={deleteOpen ? "Hide deletion form" : "Delete my account"} variant="danger" onPress={() => setDeleteOpen((value) => !value)} fullWidth />
        {deleteOpen ? (
          <>
            <Input label="Your password" value={deletePassword} onChangeText={setDeletePassword} secureTextEntry autoComplete="password" />
            <Input label="Type DELETE to confirm" value={deleteConfirm} onChangeText={setDeleteConfirm} placeholder="DELETE" />
            <Button
              label="Permanently delete"
              variant="danger"
              onPress={confirmDelete}
              loading={deleteBusy}
              disabled={deleteConfirm !== "DELETE" || !deletePassword}
              fullWidth
            />
          </>
        ) : null}
      </Card>

      <Text style={styles.note}>
        Session tokens are stored in the Android keystore. Signing out revokes the session on the server and
        deletes the token from this device.
      </Text>
    </Screen>
  );
}

const styles = StyleSheet.create({
  label: { color: colors.muted, fontSize: font.small, fontWeight: "600" },
  accountRow: { flexDirection: "row", alignItems: "center", justifyContent: "space-between" },
  chipRow: { flexDirection: "row", flexWrap: "wrap", gap: spacing.sm },
  note: { color: colors.faint, fontSize: font.tiny, lineHeight: 16 },
});
