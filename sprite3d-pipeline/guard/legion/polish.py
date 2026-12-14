"""Small tangential mesh corrections for pixels lost during triangulation."""
from frames import *
import json
data=json.loads(Path('model.json').read_text())
for obj in data['meshes']:
    name,vs,fs=obj
    a,b,c=np.array(vs)[fs].transpose(1,0,2)
    if np.sum(a*np.cross(b,c))<0:obj[2]=np.array(fs)[:,::-1].tolist()
for im,d,view,off in zip(ref,dirs,data['views'],data['offsets']):
    for v,u in {'west':[(12,7)],'south_east':[(4,15)]}.get(d,[]):
        M=np.array(view)
        def delta(vs):
            return np.array([u+.5,v+.5])-off-np.array(vs)@M.T
        obj=min(data['meshes'],key=lambda part:np.min(np.linalg.norm(delta(part[1]),axis=1)))
        vs=np.array(obj[1])
        diff=delta(vs)
        z=-15.12 if d=="west" else -8.10
        ray=np.cross(M[1],M[0])
        k=np.linalg.norm(vs-((np.array([u+.5,v+.5])-off)@M+z*ray),axis=1).argmin()
        dist=np.linalg.norm(diff[k])
        print(d,u,v,obj[0],dist)
        adjustment=(diff[k]@M)*(1+.09/dist)
        weight=np.exp(-np.sum((vs-vs[k])**2,axis=1)/.14)
        obj[1]=(vs+adjustment*weight[:,None]).round(6).tolist()
Path('model.json').write_text(json.dumps(data,separators=(',',':')))
