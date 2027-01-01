#!/usr/bin/env python3
"""Adds two months of realistic history and a filled safe bin to build 9's own database.

  seed_old.py xray.db NOW_MS   -> prints one line per bin file to create: "<bytes><TAB><binpath>"
"""
import random, sqlite3, sys

db, now = sys.argv[1], int(sys.argv[2])
c = sqlite3.connect(db)
c.execute("PRAGMA wal_checkpoint(TRUNCATE)")
r = random.Random(9)
H, D = 3_600_000, 86_400_000
apps = [f"com.example.app{i:02d}" for i in range(30)] + ["com.spotify.music", "com.whatsapp"]
folders = ["/storage/emulated/0", "/storage/emulated/0/DCIM", "/storage/emulated/0/DCIM/Camera", "/storage/emulated/0/Download",
           "/storage/emulated/0/Pictures", "/storage/emulated/0/Movies", "/storage/emulated/0/Music", "/storage/emulated/0/Android/media/com.whatsapp"] + \
          [f"/storage/emulated/0/Folder{i}" for i in range(12)]
first = now - 60 * D
# The app keeps one snapshot a day once they are 30 days old, so seed it the way it stores them:
# daily from 60 to 31 days ago, then every 6 hours. All are older than build 9's own first snapshot.
times = [now - d * D for d in range(60, 30, -1)] + [now - 29 * D + k * 6 * H for k in range(29 * 4 - 1)]
for k, t in enumerate(times):
    free = 20 * 2**30 - k * 30 * 2**20
    cur = c.execute("INSERT INTO snapshots(time,total,free,reason) VALUES(?,?,?,?)", (t, 64 * 2**30, free, "background"))
    sid = cur.lastrowid
    for i, p in enumerate(apps):
        data = (200 + i * 40) * 2**20 + k * (i % 5) * 2**18
        cache = (720 * 2**20 if p == "com.spotify.music" and k % 28 > 4 else (i % 7) * 2**20)
        c.execute("INSERT INTO app_sizes VALUES(?,?,?,?,?)", (sid, p, (40 + i) * 2**20, data, cache))
    for j, f in enumerate(folders):
        c.execute("INSERT INTO folder_sizes VALUES(?,?,?)", (sid, f, (300 + j * 90) * 2**20 + k * j * 2**17))
for i, p in enumerate(apps):
    c.execute("INSERT OR IGNORE INTO apps(pkg,label,first_seen,last_seen,removed_at) VALUES(?,?,?,?,0)", (p, f"App {i}", first, now))
for i in range(20):
    c.execute("INSERT INTO events(time,kind,title,bytes,pkg) VALUES(?,?,?,?,?)", (first + i * 3 * D, "jump", f"Move test event {i}", i * 2**20, apps[i]))
c.execute("INSERT INTO rules(name,target,folder,older_days,min_bytes,sent,action,enabled,last_run,last_count,last_bytes) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
          ("Move test: old screenshots", "SCREENSHOTS", "", 120, 0, "ANY", "BIN", 0, now - D, 3, 12 * 2**20))
c.execute("INSERT INTO rules(name,target,folder,older_days,min_bytes,sent,action,enabled,last_run,last_count,last_bytes) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
          ("Move test: edits folder", "FOLDER", "Movies/Edits", 30, 50 * 2**20, "ANY", "BIN", 0, 0, 0, 0))
c.execute("INSERT OR REPLACE INTO budgets VALUES(?,?,?,?,?)", ("com.spotify.music", 1, 2**30, 0, 0))
c.execute("INSERT OR REPLACE INTO budgets VALUES(?,?,?,?,?)", ("/storage/emulated/0/DCIM", 0, 8 * 2**30, now - 2 * D, 1))
for i in range(3):
    c.execute("INSERT INTO powerlog(time,kind,target,description,undo,undone) VALUES(?,?,?,?,?,?)", (now - i * D, "freeze", apps[i], f"Froze App {i}", "unfreeze", i % 2))
# Photo checks are left to the app's own scan, which forgets checks for photos that aren't there.
items = [("holiday.mp4", 300_000), ("old-scan.pdf", 80_000), ("WhatsApp Video 2026.mp4", 250_000), ("screenshot_1.png", 40_000)]
out = []
for n, (name, size) in enumerate(items):
    bid = 9001 + n
    binpath = f"/storage/emulated/0/.StorageXrayBin/{bid}__{name}"
    c.execute("INSERT INTO bin(id,original,binpath,size,binned_at,expires_at,source,is_folder,state,done_at) VALUES(?,?,?,?,?,?,?,0,0,0)",
              (bid, f"/storage/emulated/0/Download/XrayMove/{name}", binpath, size, now - 2 * D, now + 12 * D, "Move test"))
    out.append(f"{size}\t{binpath}")
# Two finished items, so the "freed so far" history comes along too.
c.execute("INSERT INTO bin(original,binpath,size,binned_at,expires_at,source,is_folder,state,done_at) VALUES(?,?,?,?,?,?,0,2,?)",
          ("/storage/emulated/0/Download/gone.zip", "/storage/emulated/0/.StorageXrayBin/9100__gone.zip", 5 * 2**20, now - 20 * D, now - 13 * D, "Move test", now - 13 * D))
c.execute("INSERT INTO bin(original,binpath,size,binned_at,expires_at,source,is_folder,state,done_at) VALUES(?,?,?,?,?,?,0,1,?)",
          ("/storage/emulated/0/Download/back.jpg", "/storage/emulated/0/.StorageXrayBin/9101__back.jpg", 2 * 2**20, now - 9 * D, now - 2 * D, "Move test", now - 8 * D))
c.commit()
c.execute("PRAGMA wal_checkpoint(TRUNCATE)")
c.execute("PRAGMA journal_mode=DELETE")
c.close()
print("\n".join(out))
