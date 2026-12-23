# Builds the adaptive launcher icon from the Windows browser's icon.
#   python tools/make_icon.py ../MyBrowserWindows/Assets/app.ico
import sys
from pathlib import Path

from PIL import Image

# Size of the source tile inside the 108dp adaptive layer. The tile brings its own dark background, so it is
# larger than the visible 72dp: its rounded corners are cut off and the leaf stays inside the safe zone.
ART_DP = 92

art = Image.open(sys.argv[1]).convert('RGBA')
res = Path(__file__).resolve().parent.parent / 'app' / 'src' / 'main' / 'res'
for name, scale in {'mdpi': 1, 'hdpi': 1.5, 'xhdpi': 2, 'xxhdpi': 3, 'xxxhdpi': 4}.items():
    side = round(108 * scale)
    box = round(ART_DP * scale)
    layer = Image.new('RGBA', (side, side), (0, 0, 0, 0))
    layer.paste(art.resize((box, box), Image.LANCZOS), ((side - box) // 2, (side - box) // 2))
    out = res / f'mipmap-{name}'
    out.mkdir(parents=True, exist_ok=True)
    layer.save(out / 'ic_launcher_foreground.png')
