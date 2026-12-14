"""Fit a solid, segmented visual hull with an anatomical prior to the six masks."""
import json
from scipy import ndimage as nd
from skimage.measure import marching_cubes
from fit import *

# 3D coordinates in sprite pixels relative to helmet centre, +Z up, -Y forward.
step=.34
grid=np.mgrid[-14:17:step,-25:13:step,-39:11:step].astype('f')
shape=grid.shape[1:]
xyz=grid.reshape(3,-1)
def ell(center, radii, rot=None, p=2):
    v=xyz-np.array(center,'f')[:,None]
    if rot is not None:v=rot@v
    return (np.sum(abs(v/np.array(radii,'f')[:,None])**p,axis=0)**(1/p)-1)*min(radii)

def span(a,b,r):
    a,b=np.array(a,'f'),np.array(b,'f')
    d=b-a
    v=xyz-a[:,None]
    return np.linalg.norm(v-d[:,None]*np.clip(d@v/(d@d),0,1),axis=0)-r

def assemble():
    # Axes of the carried shield and the hand-held prop inferred from landmarks.
    rot=np.array([[.91,-.38,-.16],[.4,.91,.08],[.12,-.14,.984]],'f')
    blade=np.array([[.963,.27,0],[.27,-.963,0],[0,0,1]],'f')
    yield 'Helm',np.minimum.reduce([ell((0,0,.4),(5.4,5.25,4.55)),ell((0,.4,3.8),(1,4.2,2.4)),ell((0,3,-4.8),(5.1,2.4,5.8))])
    yield 'Gesicht',np.minimum(ell((0,-.8,-3.3),(4.55,4.65,5.6)),ell((0,-5.7,-2.1),(1.6,2.1,1.7)))
    yield 'Tunika',np.minimum(ell((0,0,-15.8),(6.1,5.7,9.3),p=2.6),ell((0,.1,-20.4),(6.3,5.95,4.2),p=3))
    yield 'Schild',np.minimum(ell((9,-.35,-15.9),(1.35,7.45,9.6),rot,3.6),ell((10.3,-1,-16),(1.8,2,2)))
    yield 'Schwert',np.minimum.reduce([ell((-5,-13.6,-17.35),(1.48,7.8,1.22),blade,2.5),span((-6.7,-7.7,-17.4),(-8.9,-1.7,-17.2),1.06),span((-6.8,-7.3,-20),(-6.8,-7.3,-14.5),.85)])
    for i,side in [(-1,'R'),(1,'L')]:
        yield 'Arm.'+side,np.minimum.reduce([span((i*4.5,0,-10.4),(i*7,-.6,-15.2),2.52),span((i*7,-.6,-15.2),(i*7,-5 if i<0 else -2,-17.2),2.08)])
        yield 'Bein.'+side,np.minimum.reduce([span((i*2.85,0,-21),(i*2.85,.1,-30.8),2.15),ell((i*3,-1.35,-31.25),(2.65,4.25,2.7),p=2.8)])

def sample(a,x,y):
    return nd.map_coordinates(a,[y,x],order=1,mode='nearest')
def main():
    parts={}
    for name,v in assemble():parts[name]=v
    prior=np.minimum.reduce(list(parts.values()))
    hull=np.full_like(prior,-100)
    proj=[]
    for view,center,img in zip(m,off,ref):
        mask=np.pad(img[:,:,3]>0,10)
        d=nd.distance_transform_edt(~mask)-nd.distance_transform_edt(mask)
        d-=np.sign(d)*.5
        a,b=view.astype('f')@xyz+center.astype('f')[:,None]-.5
        hull=np.maximum(hull,sample(d.astype('f'),a+10,b+10))
        proj.append((a,b))
    # Smooth the stepped boundary. Penalize growth into unobserved, empty regions.
    def smooth(a,sig):return nd.gaussian_filter(a.reshape(shape),sig/step).ravel()
    f=smooth(np.maximum(hull,prior-1.6),.42)-.16
    # Cover all measured foreground rays with local, connected volume.
    # Select the least expensive surface point on each missing ray.
    for margin in [.22]:
        add=np.zeros_like(f)
        for (u,v),img in zip(proj,ref):
            h,w=img.shape[:2]
            x,y=np.rint(u).astype(int),np.rint(v).astype(int)
            valid=(x>=0)&(x<w)&(y>=0)&(y<h)&(np.hypot(u-x,v-y)<.27)
            idx=np.where(valid)[0]
            key=x[idx]+w*y[idx]
            cost=f[idx]+.09*np.maximum(prior[idx],0)
            best=np.full(w*h,np.inf)
            np.minimum.at(best,key,cost)
            keep=(cost==best[key]) & (img[:,:,3].ravel()[key]>0)
            q=idx[keep]
            add[q]=np.maximum(add[q],np.maximum(0,f[q]+margin))

        # guarantee the growth remains local even on small protrusions
        peak=np.zeros(shape,'f')
        for k in np.flatnonzero(add>.03):
            ijk=np.unravel_index(k,shape)
            box=tuple(slice(max(0,j-11),j+12) for j in ijk)
            r2=sum((grid[t][box]-xyz[t,k])**2 for t in range(3))
            peak[box]=np.maximum(peak[box],add[k]*np.exp(-r2/2.5))
        f-=peak.ravel()
    from refine import refine
    f=refine(f.reshape(shape),m,off,ref,grid,step).ravel()
    # Split into independently editable solids. Interior interfaces follow the prior.
    meshes=[]
    for i,(name,dist) in enumerate(parts.items()):
        other=np.minimum.reduce([val for n,val in parts.items() if n!=name])
        field=np.maximum(f,(dist-other)*.5-.065).reshape(shape)
        field=nd.gaussian_filter(field,.55)-.035
        components,n=nd.label(field<0)
        sizes=np.bincount(components.ravel())
        field[sizes[components]<70]=.2
        verts,faces,_,_=marching_cubes(field,level=0,allow_degenerate=False)
        verts=verts*step+xyz[:,0]
        print(name,len(verts),n)
        meshes.append([name,verts.round(5).tolist(),faces.tolist()])
    Path('model.json').write_text(json.dumps(dict(meshes=meshes,views=m.tolist(),offsets=off.tolist(),directions=dirs),separators=(',',':')))
if __name__=='__main__':
    main()
