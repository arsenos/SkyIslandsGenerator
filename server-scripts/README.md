# Server scripts (Windows)

Helper scripts for running the Sky Islands Hytale server on your own PC.
Copy this whole `server-scripts` folder somewhere handy, for example
`C:\HytaleServerTest\server-scripts`.

## start-server.bat / start-server.ps1 - auto-restart on crash

Double-click `start-server.bat` instead of starting the server the old way
(the `cmd` window running `java -jar HytaleServer.jar --assets Assets.zip`).

- The server runs in that same window, so you type commands there as before (`stop`, etc.).
- Typing `stop` shuts it down for good: the script sees a clean exit and ends.
- If the server crashes, the script writes a line to `C:\HytaleServerTest\logs\restarts.log`,
  waits 10 seconds and starts it again. Press **Q** during the countdown to cancel.
- If it crashes 5 times within 10 minutes it gives up and tells you, so it never loops forever.
- It refuses to start if a Hytale server is already running (two servers on one world can damage it).

Defaults are at the top of `start-server.ps1`: server folder `C:\HytaleServerTest`,
IntelliJ's Java (or `java` on PATH if that file is gone), and 6 GB of memory (`-Xmx 6G`).
You can override them, e.g. `start-server.bat -Xmx 8G`.

If typing `stop` ever makes the script restart the server anyway, just press Q
during the 10-second countdown, and tell Claude so the script can be adjusted.

## backup-frequent.ps1 - gentle quick backup every 15 minutes

Double-click `setup-frequent-backup.bat` once. It registers **SkyIslands Quick Backup**, which runs
`backup-frequent.ps1` every 15 minutes at the lowest priority, copying only files that changed, one at
a time with a small pause (`-GapMs`), into `C:\HytaleServerTest-QuickBackups\slot-01 ... slot-48`
(the last 12 hours; change with `-Slots`). Each slot has a `taken-at.txt`. Log:
`quick-backup-log.txt` in that folder. `setup-frequent-backup.bat -Check` / `-Remove`.
If you set it up before batch 13 (12 slots), run `setup-frequent-backup.bat` again to get 48.

At the end of each run it also runs `cleanup-auto-backups.ps1`, which tidies the server's own hourly
backups in `C:\HytaleBackups\auto`: it keeps every zip from the last 24 hours plus the newest one of
each day for the 7 days before, and deletes the rest (only .zip files in that folder). Try
`cleanup-auto-backups.ps1 -WhatIf` first to see what it would delete.

## backup-offsite.ps1 - copy the world somewhere else

The server's own hourly backups sit on the same disk as the server. If that disk dies,
or the PC is stolen or wiped, they are gone too. This script zips the world
(`universe`), the plugin data folders in `mods` (not the .jar files) and the
`permissions.json` / `config.json` / `bans.json` / `whitelist.json` files into
`SkyIslands-yyyy-MM-dd_HHmm.zip` and puts it in a second place. It keeps the newest 14 zips
(change with `-Keep`).

Run it by hand once to test (in PowerShell):

    powershell -NoProfile -ExecutionPolicy Bypass -File C:\HytaleServerTest\server-scripts\backup-offsite.ps1 -Destination "C:\SkyIslandsBackups"

### Run it every 6 hours automatically: setup-offsite-backup.bat

Double-click `setup-offsite-backup.bat` and type the backup folder when asked
(press Enter to use `C:\SkyIslandsBackups` on this PC; a shared folder on another PC such as
`\\PCNAME\SkyIslandsBackups` also works, and a run is skipped and logged in
`offsite-backup-log.txt` next to the script if that PC can't be reached).
It then:

1. registers a Task Scheduler job called **SkyIslands Offsite Backup** that runs
   `backup-offsite.ps1` every 6 hours (and soon after the PC wakes if a run was missed),
2. runs it once right away to test it, and shows the result (OK, OK with a few locked
   files skipped, or FAILED),
3. prints how to check or remove the job.

Keep `setup-offsite-backup.bat`, `setup-offsite-backup.ps1` and `backup-offsite.ps1` in the
same folder. Run it again any time to change the folder: it replaces the old job.

    setup-offsite-backup.bat -Destination "D:\SkyIslandsBackups"   (no question asked)
    setup-offsite-backup.bat -Check                                (last result, next run)
    setup-offsite-backup.bat -Remove                               (delete the job; zips stay)

Other options: `-ServerDir` (default `C:\HytaleServerTest`), `-Keep` (default 14 zips),
`-EveryHours` (default 6), `-SkipTest` (register without the test run).

The job runs while you are logged in to Windows, which a cloud folder needs to upload anyway.
Each run adds a line to `backup-log.txt` in the backup folder.

The top of `backup-offsite.ps1` also has the manual Task Scheduler steps, if you prefer to set
it up by hand.

### Picking a destination

- **A cloud-synced folder** (best for most people): e.g. `C:\Users\<you>\OneDrive\SkyIslandsBackups`
  or your Google Drive for desktop folder. The zip is uploaded automatically, so it survives
  a dead PC. Check your free cloud space: each zip can be large.
- **A USB drive or second internal drive**: e.g. `E:\SkyIslandsBackups`. Survives a dead
  main disk, but not a fire or theft if it sits next to the PC. A USB drive must be
  plugged in when the backup runs.
- **Not** a folder on the same drive as the server: a backup on the same disk does not
  survive that disk dying. The script refuses a folder inside the server folder and warns
  about the same drive.

The server can keep running during a backup. A few files it holds locked may be skipped;
the summary lists them. The script copies to your Windows temp folder first, so C: needs
free space about the size of the world.

### Test a restore (do this once, before you need it)

1. Make a copy of the whole server folder, e.g. `C:\HytaleRestoreTest`.
2. In the copy, delete the `universe` folder.
3. Unzip a backup zip into the copy (it contains `universe`, `mods`, and the .json files).
   Let it replace files when asked.
4. Stop the real server, then start the copy:
   `start-server.bat -ServerDir C:\HytaleRestoreTest`
5. Join and check your islands are there. Type `stop`, then delete the test copy.

Never run the copy and the real server at the same time.

## What auto-restart cannot fix

Auto-restart only helps when the server program crashes. It does nothing if the PC is
off, asleep or restarting for Windows Update. For a public server:

- Settings > System > Power: set "Sleep" to **Never** when plugged in.
- Settings > Windows Update > Advanced options: set **Active hours** to cover when players are on.
- After a PC restart, double-click `start-server.bat` again.
