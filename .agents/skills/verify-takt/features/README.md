# Takt verification map

Start with [verify-takt](../SKILL.md). Assume English on a fresh interactive fixture. Use the actual localized text in the snapshot on any other installation. Each feature lists a user entry point and the closest existing deterministic check. Record a skipped entry point with its reason.

- [UIS exams](uis-exams.md) — connected account, subject, exam list and calendar.
- [Timetable](timetable.md) — date navigation and lesson visibility.
- [Selective backup restore](backup.md) — JSON and Documents/Takt review and apply.
- [Restored planning and reminders](planning.md) — first frame and OS delivery.

## Disposable AVD on tmpfs

Use for a short isolated run on the Ryoku workstation. Confirm `/tmp` is tmpfs and check free RAM with `free -h`. The tested recipe used 2 GiB Android RAM and a 3 GiB sparse data partition. If free memory is tight or swap is busy, avoid starting the emulator while compiling.

```bash
findmnt -T /tmp -n -o FSTYPE
takt_evidence=$(mktemp -d "${TMPDIR:-/tmp}/takt-verify.XXXXXX")
chmod 700 "$takt_evidence"
takt_avd="takt-ram-qa-$(basename "$takt_evidence")"
printf 'no\n' | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd \
  --name "$takt_avd" --package 'system-images;android-35;google_apis;x86_64' \
  --device pixel_5 --path "$takt_evidence/$takt_avd.avd"
```

Before boot, update these keys in that new AVD's `config.ini`:

```ini
fastboot.forceColdBoot=yes
fastboot.forceFastBoot=no
firstboot.bootFromDownloadableSnapshot=no
firstboot.bootFromLocalSnapshot=no
firstboot.saveToLocalSnapshot=no
hw.ramSize=2048
hw.cpu.ncore=2
disk.dataPartition.size=3G
```

Check `findmnt -T "$takt_evidence" -n -o FSTYPE` before booting this recipe. Use `device_list` and `device_open` for the newly named AVD. Store the action evidence beside the `.avd` directory so deletion of the AVD leaves the evidence intact. This is a throwaway test device and its app data disappears on cleanup.
