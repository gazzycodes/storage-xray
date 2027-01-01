#!/usr/bin/env python3
"""Prints row counts per table as JSON: counts.py xray.db"""
import json, sqlite3, sys
T = ["snapshots", "app_sizes", "folder_sizes", "apps", "events", "bin", "budgets", "rules", "photo_prints", "powerlog"]
c = sqlite3.connect(sys.argv[1])
out = {t: c.execute(f"SELECT COUNT(*) FROM {t}").fetchone()[0] for t in T}
out["_active_bin"] = c.execute("SELECT COUNT(*) FROM bin WHERE state=0").fetchone()[0]
out["_rule_names"] = sorted(r[0] for r in c.execute("SELECT name FROM rules"))
out["_budgets"] = sorted(r[0] for r in c.execute("SELECT key FROM budgets"))
out["_bin_rows"] = sorted([r[0], r[1], r[2]] for r in c.execute("SELECT original, expires_at, state FROM bin"))
print(json.dumps(out))
