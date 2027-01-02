# The sounds of the six mounts, all made here from noise and tones: no recordings. Run: python mount_sounds.py <out folder> <ffmpeg>
import sys,os
import numpy as np,subprocess,wave
SR=48000; rng=np.random.default_rng(7)
T=lambda d:np.arange(int(d*SR))/SR
def noise(d): return rng.standard_normal(int(d*SR))
def band(x,lo,hi):
    F=np.fft.rfft(x);f=np.fft.rfftfreq(len(x),1/SR)
    g=1/(1+(lo/np.maximum(f,1))**6)**.5/(1+(f/hi)**6)**.5
    return np.fft.irfft(F*g,len(x))
def sweep(x,f0,f1,q=1.2,n=2048):   # moving band over noise
    hop=n//4;w=np.hanning(n);y=np.zeros(len(x)+n);x=np.pad(x,(0,n))
    f=np.fft.rfftfreq(n,1/SR)+1;L=len(y)-n
    for i in range(0,L,hop):
        p=i/L;c=f0*(f1/f0)**p if not callable(f0) else f0(p)
        y[i:i+n]+=np.fft.irfft(np.fft.rfft(x[i:i+n]*w)*np.exp(-(np.log2(f/c)*q)**2),n)*w
    return y[:L]/1.5
def pts(d,*p):
    t=T(d);return np.interp(t,[a*d for a,_ in p],[b for _,b in p])
def dec(d,k): t=T(d);return np.exp(-t*k)*np.minimum(1,t/.002)
def tone(d,f,h=(1,),vib=0,vr=5):
    t=T(d);f=np.broadcast_to(f,t.shape)*(1+vib*np.sin(2*np.pi*vr*t));ph=2*np.pi*np.cumsum(f)/SR
    return sum(a*np.sin(ph*(i+1)) for i,a in enumerate(h))
def n(x,l=1): return x/max(1e-9,np.abs(x).max())*l
def bell(f,d=1.5,k=3): 
    return n(sum(a*tone(d,f*r)*dec(d,k*s) for r,a,s in((1,1,1),(2.01,.5,1.5),(2.76,.35,2.2),(5.4,.18,4))))
def tick(f=2200,d=.09): return n(band(noise(d),f*.6,f*1.7)*dec(d,70)+.7*tone(d,f*.45)*dec(d,55))
def thump(f=70,d=.5,k=9): t=T(d);return n(tone(d,f*(1+1.2*np.exp(-t*30)),(1,.3))*dec(d,k)+.25*band(noise(d),100,900)*dec(d,25))
class M:
    def __init__(s,d): s.y=np.zeros(int(d*SR))
    def a(s,at,x,l=1):
        i=int(at*SR);x=x[:len(s.y)-i];s.y[i:i+len(x)]+=x*l;return s
    def done(s,wet=.22):
        d=1.4;ir=band(noise(d),250,5200)*np.exp(-T(d)*4.2);N=len(s.y)+len(ir)
        r=np.fft.irfft(np.fft.rfft(s.y,N)*np.fft.rfft(ir,N),N)
        y=np.pad(s.y,(0,len(ir)))+n(r,np.abs(s.y).max()*wet)
        y=band(y,35,15000);y=n(np.tanh(n(y,1.3)),.84)
        k=int(.35*SR);y[-k:]*=np.linspace(1,0,k);return y
S={}
def air(d,l=1): return n(band(noise(d),250,1800)*pts(d,(0,.1),(.3,1),(.7,.9),(1,0)),l)
def giggle(f0=620,k=5):
    g=M(k*.14+.3)
    for i in range(k):
        q=.11;f=pts(q,(0,f0*1.25),(1,f0*.92))*(1-.045*i);v=tone(q,f,(1,.55,.3,.18))*np.sin(np.pi*T(q)/q)**.7
        g.a(i*.14,n(v+.25*band(noise(q),1500,5000)*np.sin(np.pi*T(q)/q)),.9-.08*i)
    return n(g.y)
def creak(d,f): 
    t=T(d);r=np.cumsum(pts(d,(0,f),(.5,f*1.7),(1,f*.8)))/SR;return n(band((r%1<.12)*1.-.12,300,2400)*np.sin(np.pi*t/d))
def squeak(f,d=.13): return n(tone(d,pts(d,(0,f),(.4,f*1.35),(1,f*.95)),(1,.3))*np.sin(np.pi*T(d)/d)**.8)
def whistle(d,l=1): return n(sum(tone(d,f*pts(d,(0,.93),(.12,1),(.85,1),(1,.95)),(1,.35,.15),.006,6) for f in(523,659,784))*pts(d,(0,0),(.08,1),(.8,.9),(1,0))+.9*band(noise(d),1500,6000)*pts(d,(0,0),(.1,.6),(1,0)),l)

def put(k,m,wet=.2,top=.84): S[k]=m.done(wet)*(top/.84)
def shape(x,*p): return n(x*pts(len(x)/SR,*p))
def hum(d,a,b,l=1,h=(1,.35,.12)): return n(tone(d,pts(d,(0,a),(1,b)),h,.01,5)*pts(d,(0,0),(.2,1),(.75,.8),(1,0)),l)
def flap(d,f=9,lo=400,hi=1500): t=T(d);return n(band(noise(d),lo,hi)*(.5+.5*np.sin(2*np.pi*f*t))**3*pts(d,(0,.6),(.3,1),(1,0)))
G,B,P,V,W,K=('Clocksheet_Ghost','Gear_Zombie_Balloon','Ghost_Pirate_Boat','Pendulum_Bat','Toy_Train_Whale','Crystal_Coffin_Kite')
# ---- the beat each one flies to
put(G+'_Lead',M(.55).a(.02,tick(1900),.6).a(.2,tick(1500),.35).a(.05,flap(.45),.18),.25,.5)
put(B+'_Lead',M(.6).a(.02,thump(95,.16,26),.6).a(.05,tick(1200),.25).a(.27,thump(123,.16,26),.5).a(.3,tick(1500),.2),.15,.5)
put(P+'_Lead',M(1).a(.02,shape(band(noise(.9),110,900),(0,0),(.3,1),(1,0)),.45).a(.1,tone(.8,pts(.8,(0,62),(1,54)),(1,.6,.35))*pts(.8,(0,0),(.3,.3),(1,0)),.6),.25,.5)
put(V+'_Lead',M(.45).a(.02,tick(2300),.6).a(.16,tick(2700),.35).a(.03,shape(sweep(noise(.3),900,350),(0,0),(.3,1),(1,0)),.45),.15,.5)
put(W+'_Lead',M(.6).a(.02,n(band(noise(.16),180,2600)*dec(.16,22)),.65).a(.02,thump(80,.16,26),.5).a(.28,n(band(noise(.16),180,2200)*dec(.16,26)),.45),.3,.5)
put(K+'_Lead',M(1).a(.02,bell(660,.9,4.5),.3).a(.03,hum(.9,330,332),.25).a(.15,bell(990,.7,6),.14),.4,.5)
# ---- a hard turn
put(G+'_Turn',M(.8).a(.05,tick(1300),.5).a(.16,tick(1500),.45).a(.27,tick(1700),.4).a(.05,flap(.7,13),.4))
put(B+'_Turn',M(.9).a(.02,creak(.7,26),.5).a(.3,squeak(520,.3),.2))
put(P+'_Turn',M(1.2).a(.02,creak(1.1,34),.7).a(.55,thump(62,.5,7),.4),.3)
put(V+'_Turn',M(.8).a(.02,shape(band(noise(.35),2500,7000)*(np.sin(2*np.pi*38*T(.35))>0),(0,.3),(.4,1),(1,0)),.3).a(.4,squeak(1900),.25).a(.55,squeak(1600),.18))
put(W+'_Turn',M(1).a(.02,creak(.8,30),.55).a(.3,hum(.6,190,150),.25),.35)
put(K+'_Turn',M(.9).a(.02,creak(.5,44),.4).a(.45,thump(210,.2,24),.5).a(.5,bell(1320,.4,10),.15),.3)
# ---- it comes
put(G+'_Call',M(1.6).a(.02,hum(1,220,440),.35).a(.1,flap(1.1),.5).a(.95,giggle(620,3),.4),.35)
put(B+'_Call',M(1.8).a(.02,shape(band(noise(.9),90,1400),(0,0),(.1,1),(1,0)),.7).a(.8,thump(95,.16,26),.5).a(.95,thump(123,.16,26),.5).a(1.1,hum(.5,196,233,1,(1,.6,.35)),.3))
put(P+'_Call',M(2).a(.02,bell(1175,1.3,3.2),.5).a(.28,bell(1175,1.5,2.6),.55).a(.6,creak(.9,30),.35).a(.5,air(1.3),.35),.35)
put(V+'_Call',M(1.2).a(.02,flap(.7,14,300,1200),.7).a(.55,squeak(1900),.35).a(.7,squeak(2150),.35),.25)
put(W+'_Call',M(1.9).a(.02,whistle(.28),.45).a(.38,whistle(.5),.5).a(.8,hum(1,150,260),.45),.4)
put(K+'_Call',M(1.6).a(.02,bell(660,.9,5),.25).a(.14,bell(880,.9,5),.27).a(.26,bell(990,.9,5),.29).a(.38,bell(1320,1.1,3),.32).a(.1,air(1.3),.3),.4)
# ---- it goes home
put(G+'_Home',M(1.5).a(.02,hum(1,440,200),.35).a(.1,flap(1,11),.45).a(.9,tick(1500),.3),.4)
put(B+'_Home',M(1.6).a(.02,shape(sweep(noise(1.3),3800,900),(0,1),(.5,.5),(1,0)),.5).a(.3,hum(.9,262,196,1,(1,.6,.35)),.3))
put(P+'_Home',M(1.9).a(.02,bell(1175,1.5,2.6),.5).a(.2,creak(.8,28),.35).a(.4,air(1.3),.35),.4)
put(V+'_Home',M(1.1).a(.02,flap(.9,15,300,1300),.6).a(.1,squeak(1500),.3).a(.25,squeak(1250),.2),.3)
put(W+'_Home',M(1.8).a(.02,whistle(.35),.4).a(.45,hum(1.2,260,130),.5),.45)
put(K+'_Home',M(1.7).a(.02,bell(1320,1,4),.28).a(.16,bell(990,1,4),.28).a(.32,bell(660,1.3,3),.3),.45)
# ---- the boost
t=T(1)
m=M(2.6)
for i in range(7): m.a(.02+.35*(i/7)**.85,tick(1500+170*i),.35+.03*i)
put(G+'_Boost',m.a(.4,flap(1.8,16),.8).a(.4,air(1.9),.35).a(1.9,giggle(),.4),.3)
m=M(3).a(.02,shape(band(noise(1),90,1400),(0,0),(.06,1),(.8,.8),(1,0)),.9)
for i in range(12): m.a(.6+i*.115,thump(95+(i%2)*28,.16,26),.5).a(.63+i*.115,tick(1200+300*(i%2)),.2)
put(B+'_Boost',m.a(2,shape(sweep(noise(.9),4200,900),(0,1),(.5,.5),(1,0)),.5))
rp=pts(2.4,(0,9),(.35,23),(.8,23),(1,8));p=np.cumsum(rp)/SR
put(P+'_Boost',M(3).a(.02,n(band(noise(.35),150,3500)*dec(.35,13)),.95).a(.02,thump(85,.5,8),.8).a(.3,n((.35+.65*np.abs(np.sin(np.pi*p))**3)*band(noise(2.4),110,1100)*pts(2.4,(0,0),(.2,1),(.8,.9),(1,0))),.85).a(.3,n(tone(2.4,rp*4,(1,.7,.5,.3))*pts(2.4,(0,0),(.25,1),(.8,.9),(1,0))),.3),.3)
m=M(2.2).a(.02,tick(900,.14),1).a(.02,thump(140,.35,14),.8).a(.02,bell(310,1,5),.35).a(.2,n(sweep(noise(1.6),lambda p:2600*(.14)**np.sin(np.pi*min(1,p*1.05)),0)*pts(1.6,(0,.05),(.5,1),(1,0))),1)
for i in range(3): m.a(1.6+i*.14,tick(1700+250*i),.6)
put(V+'_Boost',m,.28)
m=M(3.2).a(.02,whistle(.25),.5).a(.33,whistle(.55),.6);a=.9
for i in range(14): m.a(a,n(band(noise(.13),180,2600)*dec(.13,22)),.7 if i%4==0 else .5).a(a,thump(80,.14,28),.4);a+=max(.1,.2-.012*i)
put(W+'_Boost',m,.35)
m=M(3)
for i in range(7): m.a(.02+i*.08,bell(660*2**([0,3,7,10,12,15,19][i]/12),.7,6),.2+.04*i)
for r,l in((1,.5),(1.5,.35),(2,.35),(3,.15)): m.a(.65,bell(880*r,2.3,1.6),l)
put(K+'_Boost',m.a(.6,air(2),.35),.4)
# ---- the same for all
put('Drift',M(1.3).a(.02,shape(sweep(noise(1.2),1700,500),(0,0),(.2,1),(1,0)),.7),.15,.6)
put('Tired',M(1.2).a(.02,thump(90,.2,18),.6).a(.25,thump(75,.25,16),.5).a(.4,shape(sweep(noise(.7),1500,300),(0,0),(.15,1),(1,0)),.4),.2,.6)
put('Friend',M(1).a(.02,giggle(560,2),.45).a(.35,bell(988,.6,6),.3),.25,.6)
w_=band(noise(5),120,900)*(.75+.25*np.sin(2*np.pi*.4*T(5)))+.35*band(noise(5),900,2600)*(.6+.4*np.sin(2*np.pi*.27*T(5)+1))
S['Wind']=n(w_[:4*SR]*pts(4,(0,0),(.25,1),(.75,1),(1,0)),.55)
def brass(d,f,l=1):
    t=T(d);e=np.minimum(1,t/.03)*pts(d,(0,1),(.75,.85),(1,0))
    return n(band(tone(d,f*(1+.03*np.exp(-t*25)),(1,.9,.75,.6,.45,.3,.2),.006,6)*e,200,5000),l)
S['../Goblin_Toot']=M(1.3).a(.02,brass(.16,392),.8).a(.22,brass(.16,392),.8).a(.42,brass(.6,523),1).done(.2)
OUT=sys.argv[1]
for k,y in S.items():
    assert np.isfinite(y).all()
    k=k[3:] if k.startswith('../') else 'Mount_'+k;f=os.path.join(OUT,k+'.wav')
    w=wave.open(f,'wb');w.setparams((1,2,SR,0,'NONE',''));w.writeframes((y*32767).astype('<i2').tobytes());w.close()
    subprocess.run([sys.argv[2],'-y','-loglevel','error','-i',f,'-c:a','libvorbis','-q:a','4',f[:-4]+'.ogg'],check=True);os.remove(f)
    print(k,round(len(y)/SR,2),'peak',round(float(np.abs(y).max()),2))
