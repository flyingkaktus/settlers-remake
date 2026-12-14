"""Build game-size frames from Blender output. References are only used for scoring."""
import csv
from pathlib import Path
from statistics import mean
from PIL import Image, ImageFont, ImageDraw

HERE = Path(__file__).resolve().parent
REF = HERE.parent / 'output/roman/sprites_figures_nomat'
DIRECTIONS = ['south_west', 'west', 'north_west', 'north_east', 'east', 'south_east']
OUTPUT = HERE / 'sprites'
OUTPUT.mkdir(exist_ok=True)

def sprite(path):
    frame = Image.open(path).convert('RGBA').resize((64,64), Image.Resampling.BOX)
    assert frame.getbbox() and min(frame.getbbox()[:2]) > 0 and max(frame.getbbox()[2:]) < 64
    for y in range(64):
        for x in range(64):
            r,g,b,a = frame.getpixel((x,y))
            frame.putpixel((x,y), (r & 248,g & 252,b & 248,255) if a >= 128 else (0,0,0,0))
    return frame

def points(im):
    return {(x,y): im.getpixel((x,y)) for y in range(im.height)
            for x in range(im.width) if im.getpixel((x,y))[3]}

def score(frame, ref):
    # PNGs have no world anchor. Allow integer translation only, no warp or rescale.
    a,b = points(frame),points(ref)
    counts = {}
    for x,y in a:
        for u,v in b:
            d = x-u, y-v
            counts[d] = counts.get(d,0)+1
    dx,dy = max(counts, key=counts.get)
    n = counts[dx,dy]
    identical = a == {(x+dx,y+dy):p for (x,y),p in b.items()}
    return [frame.width,frame.height,ref.width,ref.height,len(a),len(b),
            round(100*n/(len(a)+len(b)-n),2), identical]

def label(x,y,message,size=15):
    font = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',size)
    draw.text((x,y),message,font=font,fill='#eee6c9',anchor='mm')

board = Image.new('RGB',(960,562),'#19221f')
draw = ImageDraw.Draw(board)
rows=[]
for i,abbrev in enumerate(['SW','W','NW','NO','O','SO']):
    label(i*160+80,20,abbrev)
for index,variant in enumerate(['studio','field']):
    y = 41+index*260
    folder = OUTPUT/variant
    folder.mkdir(exist_ok=True)
    label(480,y+10, ['Aurelius   /   erster Entwurf', 'Feldwache   /   überarbeitet'][index],16)
    strip=Image.new('RGBA',(384,64))
    for i,d in enumerate(DIRECTIONS):
        frame = sprite(HERE/'renders'/variant/(d+'.png'))
        strip.paste(frame,(i*64,0))
        crop = frame.crop(frame.getbbox())
        crop.save(folder/(d+'.png'))
        ref = Image.open(REF/('roman_figure_swordsman_l1_'+d+'.png')).convert('RGBA')
        rows.append([variant,d,*score(crop,ref)])
        x = i*160
        draw.rectangle((x+1,y+27,x+158,y+244),fill=['#526338','#596d40'][i%2])
        for scale,cy in [(1,y+53),(4,y+160)]:
            zoom = frame.resize((64*scale,64*scale),Image.Resampling.NEAREST)
            board.paste(zoom,(x+80-round((frame.getbbox()[0]+frame.getbbox()[2])*scale/2),cy-round((frame.getbbox()[1]+frame.getbbox()[3])*scale/2)),zoom)
    strip.save(OUTPUT/(variant+'.png'))
    print(variant, 'Mean IoU',mean(r[-2] for r in rows[-6:]))
board.save(OUTPUT/'Vergleich.png')
with (OUTPUT/'metrics.csv').open('w') as f:
    w = csv.writer(f)
    w.writerow(['variant','direction','width','height','ref_width','ref_height','pixels','ref_pixels','iou_percent','identical_rgba'])
    w.writerows(rows)
