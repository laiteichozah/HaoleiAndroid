#!/usr/bin/env python3
"""Create the synthetic demo database from local, fictional records only."""
from pathlib import Path
import subprocess,sys
root=Path(__file__).resolve().parents[1]
subprocess.run([sys.executable,str(root/'tools/build_seed_db.py'),str(root/'fixtures/synthetic_snapshot_v11.json'),'--label','Synthetic development fixture (not a dictionary)','--version','3'],check=True,cwd=root)
