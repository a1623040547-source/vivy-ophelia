"""Check the two adjacent bullet lines in the private note reading fixture."""
from pathlib import Path
import json
import re
import sys
from PIL import Image
import numpy as np

def measure(folder, key):
    image = np.array(Image.open(folder / (key + '.png')).convert('L'))
    nodes = json.loads((folder / (key + '.json')).read_text())
    body, bounds = next(row for row in nodes if row[0].startswith('At the river\n'))
    assert '•  A pause\n•  A second look' in body
    x, y, right, bottom = map(int, re.findall(r'\d+', bounds))
    mask = (image[y:bottom, x:right] < 150).sum(axis=1) > 4
    runs = np.flatnonzero(np.diff(np.r_[False, mask, False])).reshape(-1, 2)
    return [(a + b) // 2 for a, b in runs if b - a >= 8]

def check(folder, large):
    top = measure(folder, 'actualRead' + large)
    end = measure(folder, 'actualEnd' + large) if (folder / ('actualEnd' + large + '.png')).exists() else top
    assert len(top) >= 4 and len(end) >= 5
    baseline = float(np.median(np.diff(end[-5:])))
    spacing = int(top[3] - top[2])
    print(large, spacing, baseline)
    return .75 * baseline <= spacing <= 1.35 * baseline

if __name__ == '__main__':
    if not all([check(Path(sys.argv[1]), size) for size in ('False','True')]):
        sys.exit('Unexpected list spacing')
