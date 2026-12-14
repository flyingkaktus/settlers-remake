import numpy as np
from scipy import ndimage as nd

def refine(field,views,offsets,refs,grid,step):
    # Minimize ray constraint violations, with a smooth displacement field.
    # A foreground pixel must intersect solid, a background pixel must miss.
    rays=[]
    origin=grid[:,0,0,0]
    for (x,y),off,img in zip(views,offsets,refs):
        v,u=np.indices((img.shape[0]+8,img.shape[1]+8)).reshape(2,-1)-4
        fg=np.pad(img[:,:,3]>0,4).ravel()
        pts=(u+.5-off[0])[:,None]*x+(v+.5-off[1])[:,None]*y
        d=np.cross(y,x)
        coords=(pts[:,None,:]+d*np.arange(-55,55,.16)[:,None]-origin)/step
        limit=np.array(field.shape)-1
        keep=((coords>=0)&(coords<limit)).all(axis=2)
        rays.append((coords[keep].T.copy().astype('f'),np.nonzero(keep)[0],fg))
    for iteration in range(12):
        pos=np.zeros_like(field)
        neg=np.zeros_like(field)
        for coords,key,fg in rays:
            vals=nd.map_coordinates(field,coords,order=1)
            best=np.full(len(fg),100,'f')
            np.minimum.at(best,key,vals)
            a=fg[key]
            keep=(a&(best[key]>-.14)&(vals<best[key]+.028)) | (~a&(vals<.15))
            ix=tuple(np.rint(coords[:,keep]).astype(int))
            corr=np.where(a[keep],-.14-best[key[keep]],.15-vals[keep])
            np.maximum.at(pos,ix,corr)
            np.minimum.at(neg,ix,corr)
        sigma=max(.32,1.05-.12*iteration)/step
        def extend(a):
            k=int(round(sigma))
            return nd.gaussian_filter(nd.maximum_filter(a,2*k+1),sigma*.66)
        field+=.92*(extend(pos)-extend(-neg))
    return field
