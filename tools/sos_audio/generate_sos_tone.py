"""Generates the two short synthetic alert tones bundled with RESQNET.

The waveforms are synthesised from sine waves here, so the bundled audio is original
and has no third-party or siren licence. Output is 16-bit PCM mono WAV at 44.1 kHz.

Usage:
    python tools/sos_audio/generate_sos_tone.py app/src/main/res/raw
"""

import math
import os
import struct
import sys
import wave


RATE = 44_100


def tone(frequency_hz, seconds, amplitude):
    """A sine tone with short fade in/out so it does not click."""
    total = int(RATE * seconds)
    fade = max(1, int(RATE * 0.012))
    samples = []
    for i in range(total):
        value = math.sin(2.0 * math.pi * frequency_hz * i / RATE)
        envelope = 1.0
        if i < fade:
            envelope = i / fade
        elif i > total - fade:
            envelope = max(0.0, (total - i) / fade)
        samples.append(int(value * amplitude * envelope * 32767.0))
    return samples


def silence(seconds):
    return [0] * int(RATE * seconds)


def write_wav(path, samples):
    with wave.open(path, "wb") as handle:
        handle.setnchannels(1)
        handle.setsampwidth(2)
        handle.setframerate(RATE)
        handle.writeframes(b"".join(struct.pack("<h", max(-32767, min(32767, s))) for s in samples))


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: generate_sos_tone.py <res/raw directory>")
    out_dir = sys.argv[1]
    os.makedirs(out_dir, exist_ok=True)

    # Emergency alert: short pulse, pause, higher pulse, pause, longer pulse.
    # About 1.1 seconds, moderate amplitude so it is noticeable but not painful.
    alert = (
        tone(987.77, 0.20, 0.55) + silence(0.12) +
        tone(1318.51, 0.20, 0.55) + silence(0.12) +
        tone(987.77, 0.45, 0.50)
    )
    write_wav(os.path.join(out_dir, "sos_alert.wav"), alert)

    # Sender confirmation: a short, softer two-note acknowledgement.
    sent = tone(659.25, 0.12, 0.32) + silence(0.07) + tone(880.00, 0.18, 0.32)
    write_wav(os.path.join(out_dir, "sos_sent.wav"), sent)


if __name__ == "__main__":
    main()
