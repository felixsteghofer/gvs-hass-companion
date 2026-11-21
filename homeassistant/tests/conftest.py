"""Run against a real installed HA runtime; all storage is temporary."""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
