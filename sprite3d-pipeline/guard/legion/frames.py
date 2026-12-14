from pathlib import Path
from PIL import Image,ImageDraw
import numpy as np
dirs='south_west west north_west north_east east south_east'.split()
ref=[np.array(Image.open(next(Path('refs').glob('*_l1_'+d+'.png'))).convert('RGBA')) for d in dirs]
def sheet(ims,path):
    a=Image.new('RGB',(126,86),'#657052')
    for i,im in enumerate(ims):
        x,y=i%3*42+4,i//3*43+4
        a.paste(Image.fromarray(im),(x,y),Image.fromarray(im))
        for j in range(0,36,5):
            ImageDraw.Draw(a).point((x+j,y-2),'white')
            ImageDraw.Draw(a).point((x-2,y+j),'white')
    a.resize((1260,860),0).save(path)
if __name__=='__main__':sheet(ref,'ref.png')
