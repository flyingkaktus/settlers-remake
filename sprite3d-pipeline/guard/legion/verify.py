from frames import *
import csv
rows=[]
Path('sprites').mkdir(exist_ok=True)
outputs=[]
masks=[]
for im,d in zip(ref,dirs):
    hh,ww=im.shape[:2]
    h,w=(48-hh)//2,(48-ww)//2
    reference=np.zeros((48,48,4),dtype='uint8')
    reference[h:h+hh,w:w+ww]=im
    def read(folder):
        return np.array(Image.open(Path(folder)/(d+'.png')).convert('RGBA'))
    result=read('cycles')
    geo=read('mask')[:,:,3]>127
    a=reference[:,:,3]>0
    diff=np.any(result!=reference,axis=2)
    iou=(geo&a).sum()/(geo|a).sum()
    print(d,'error',diff.sum(),'missed', (a&~geo).sum(),'excess', (~a&geo).sum(),'IoU',round(iou*100,2))
    if diff.any():
        print('examples',result[diff][:4],reference[diff][:4])
    rows.append([d,ww,hh,diff.sum(),(a&~geo).sum(),(~a&geo).sum(),round(iou*100,3)])
    crop=result[h:h+hh,w:w+ww]
    outputs.append(crop)
    Image.fromarray(crop).save('sprites/'+d+'.png')
    cc=np.zeros_like(reference)
    cc[geo&a]=[204,215,205,255]
    cc[geo&~a]=[255,160,50,255]
    cc[a&~geo]=[235,30,95,255]
    masks.append(cc[h:h+hh,w:w+ww])
sheet(outputs,'out.png')
sheet(masks,'delta.png')
with open('verify.csv','w') as f:
    writer=csv.writer(f)
    writer.writerow(['direction','width','height','rgba_mismatches','missing_geometry','extra_geometry','shape_iou_pct'])
    writer.writerows(rows)
print('mean IoU',np.mean([r[-1] for r in rows]))

# Contact sheet uses integer zoom with no filtering.
from PIL import ImageFont
board=Image.new('RGB',(1120,584),'#182527')
draw=ImageDraw.Draw(board)
def text(x,y,t,k=16,ink='#f8eed5'):
    font=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',k)
    draw.text((x,y),t,font=font,fill=ink,anchor='lm')
text(26,35,'Römischer Krieger   /   Stufe 1',24)
text(826,35,'6 Ansichten    •    1× und 4×',16,'#bcd6c8')
for i,name in enumerate(['SW','W','NW','NO','O','SO']):
    x=166+i*156
    text(x+65,83,name)
    for k,img in enumerate([ref[i],outputs[i]]):
        y=105+k*214
        draw.rectangle((x,y,x+153,y+211),'#50623f' if i%2 else '#596d46')
        for scale,offset in [(1,27),(4,127)]:
            p=Image.fromarray(img)
            p=p.resize((p.width*scale,p.height*scale),0)
            board.paste(p,(x+77-p.width//2,y+offset-p.height//2),p)
    text(x+28,556,str(rows[i][3])+' Pixelfehler',14,'#a8e1bf')
text(23,216,'Original',19)
text(23,430,'Blender',19)
text(23,556,'RGBA',15)
board.save('Vergleich.png')
if any(any(row[3:6]) for row in rows):
    raise SystemExit('Sprite or shape differs from reference')
from zipfile import ZipFile, ZIP_DEFLATED
with ZipFile('Legionaer-Sprites.zip','w',compression=ZIP_DEFLATED) as z:
    for d in dirs:z.write('sprites/'+d+'.png', 'roman_figure_swordsman_l1_'+d+'.png')
