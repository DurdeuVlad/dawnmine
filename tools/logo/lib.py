import math, random
from PIL import Image, ImageDraw
from px import S, RAMPS, hexrgb
N=32
def hx(h): h=h.lstrip('#'); return tuple(int(h[i:i+2],16) for i in (0,2,4))+(255,)
def mix(a,b,t): return tuple(round(a[i]+(b[i]-a[i])*t) for i in range(3))+(255,)
def canvas(c='#000000'): return Image.new('RGBA',(N,N),hx(c))
def vbands(img,stops,y0=0,y1=N,dither=True):
    """stops: list of hex colours top->bottom, banded with checker dither at seams"""
    px=img.load(); cols=[hx(s) for s in stops]; n=len(cols)
    for y in range(y0,y1):
        t=(y-y0)/max(1,(y1-y0-1))*(n-1); i=min(int(t),n-2); f=t-i
        for x in range(N):
            c=cols[i+1] if (f>0.66 or (dither and f>0.33 and (x+y)%2==0)) else cols[i]
            px[x,y]=c
def disc(img,cx,cy,r,col,ymax=None,ring=None):
    px=img.load()
    for y in range(N):
        for x in range(N):
            d=math.hypot(x+.5-cx,y+.5-cy)
            if d<=r and (ring is None or d>ring) and (ymax is None or y<=ymax): px[x,y]=hx(col) if isinstance(col,str) else col
def rows(img,x0,y0,rs,key):
    px=img.load()
    for j,r in enumerate(rs):
        for i,ch in enumerate(r):
            if ch in key and key[ch] is not None:
                X,Y=x0+i,y0+j
                if 0<=X<N and 0<=Y<N: px[X,Y]=hx(key[ch])
def paste(img,layer,outline=None):
    """composite RGBA layer; optional 1px outline colour around its alpha"""
    if outline:
        lp=layer.load(); o=Image.new('RGBA',(N,N),(0,0,0,0)); op=o.load()
        for y in range(N):
            for x in range(N):
                if lp[x,y][3]==0 and any(0<=x+dx<N and 0<=y+dy<N and lp[x+dx,y+dy][3]>0 for dx,dy in ((1,0),(-1,0),(0,1),(0,-1))):
                    op[x,y]=hx(outline)
        img.alpha_composite(o)
    img.alpha_composite(layer)
def export(img,path,size=512):
    img.convert('RGB').resize((size,size),Image.NEAREST).save(path)
