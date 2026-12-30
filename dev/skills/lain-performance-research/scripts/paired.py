"""Summarize Lain speed.clj rows using paired relative changes."""
import csv
from collections import defaultdict
from pathlib import Path
from statistics import median
import sys


def read(path):
    rows = {}
    for line in Path(path).read_text().splitlines():
        if not line.startswith(":row "):
            continue
        _, case, index, allocated, cpu = line.split()
        key = case, int(index)
        pair = int(allocated), int(cpu)
        if key in rows or min(pair) <= 0 or key[1] < 0:
            raise ValueError(f"Duplicate or invalid measurement in {path} {key}")
        rows[key] = pair
    if not rows:
        raise ValueError(f"No measurements in {path}")
    for case in {k for k, i in rows}:
        ids = sorted(i for k, i in rows if k == case)
        if ids != list(range(len(ids))):
            raise ValueError(f"Missing samples in {path} {case}")
    return rows


def main(paths):
    if not paths or len(paths) % 2:
        raise SystemExit("Supply pairs of baseline and candidate logs")
    groups = defaultdict(list)
    previous = None
    for run, (base, new) in enumerate(zip(paths[::2], paths[1::2])):
        a, b = read(base), read(new)
        if a.keys() != b.keys() or (previous is not None and previous != a.keys()):
            raise ValueError(f"Unmatched samples in run {run + 1}")
        previous = a.keys()
        for key in a:
            groups[key[0]].append((run, a[key], b[key]))
    out = csv.writer(sys.stdout)
    out.writerow(["case", "n", "base_B", "new_B", "base_cpu_ns", "new_cpu_ns",
                  "paired_B_pct", "paired_cpu_pct", "cpu_pct_by_run"])
    for case, rows in groups.items():
        values = [median(row[i][j] for row in rows) for j in (0, 1) for i in (1, 2)]
        def change(j, r=None):
            return round(median(100 * (b[j] / a[j] - 1) for run, a, b in rows
                                if r is None or run == r), 2)
        out.writerow([case, len(rows), *values, change(0), change(1),
                      " ".join(str(change(1, r)) for r in range(len(paths) // 2))])


if __name__ == "__main__":
    main(sys.argv[1:])
