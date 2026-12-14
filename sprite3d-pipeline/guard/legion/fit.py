from frames import *
from scipy.optimize import least_squares
# Feature centres in local pixel-edge coordinates. Some landmarks are occluded.
tracks=np.array([
[[16.8,6],[21,5],[12.5,6],[13.2,5.6],[9,5.6],[7.6,6]], # helmet
[[.6,27.2],[.6,15.6],[.6,7.5],[29.5,10.6],[29.5,20.7],[20.7,30.7]], # tip
[[6.4,19],[13,13.2],[5,11],[21.5,19],[15.2,23],[5.3,25.3]], # hilt
[[23,23],[20.5,22],[6.5,22],[5,14],[12,11],[16,14]], # shield
[[12,10],[14,6],[7.5,4],[18.5,4],[15,7],[13,10]], # nose
[[12,28.5],[19,30],[14.5,28],[16,29],[9,30],[7,29]], # foot
[[17.5,31],[24,28],[16,24.5],[11,24],[7,26],[8,31]], # foot
[[18.8,1],[23,1],[11.5,1.3],[13,1],[6,1],[6,1]], # crest
[[15.5,21],[21.5,19.5],[12.5,18],[13,17],[9,18],[7.6,20]], # belt
])
weights=np.array([[2]*6,[1.6]*6,[1,.6,.4,1,1,1],[1,1,1,.6,.15,.4],[1,1,.3,.2,.4,1],[.5,.4,.5,.5,.5,.5],[.4,.15,.2,.2,.3,.4],[.4]*6,[.5]*6])
angles=np.radians([-45,-90,-135,-225,-270,-315])
def matrix(ang,p):
    c,s=np.cos(ang),np.sin(ang)
    return np.stack([np.stack([c,-s,c*0],1),np.stack([-s*np.sin(p),-c*np.sin(p),-np.cos(p)*np.ones(6)],1)],1)
def unpack(t):
    m=matrix(t[:6],t[6])
    points=np.vstack([[0,0,0],t[19:].reshape(-1,3)])
    offs=t[7:19].reshape(6,2)
    return m,points,offs
def loss(t):
    m,pts,off=unpack(t)
    pred=pts@m.transpose(0,2,1)+off[:,None,:]
    return np.r_[((pred.transpose(1,0,2)-tracks)*weights[:,:,None]).ravel(),(t[:6]-angles)*7,(t[6]-.68)*5]
sol=least_squares(loss,np.r_[angles,.68,tracks[0].ravel(),np.zeros((len(tracks)-1)*3)]).x
m,pts,off=unpack(sol)
if __name__=='__main__':
    print(np.degrees(sol[:7]),pts.round(2),off.round(2),sep='\n')
    print((pts@m.transpose(0,2,1)+off[:,None,:]).round(1))
