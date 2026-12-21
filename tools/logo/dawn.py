import math, random
from lib import *
from px import S
random.seed(3)

def pick(s, hx0=21, hy0=11, L=10, B=3.2, mat='cyan', handle=(4,28)):
    # handle first (head drawn over)
    x0,y0=handle
    s.diag(x0,y0,hx0,'wood',w=3)
    for k in range(-L*4, L*4+1):
        t=k/(L*4)
        cx=hx0+t*L*.707 + (1-t*t)*B*.707
        cy=hy0+t*L*.707 - (1-t*t)*B*.707
        w=2.4*(1-abs(t))**.6+.6
        for y in range(32):
            for x in range(32):
                if math.hypot(x+.5-cx,y+.5-cy)<=w: s.p(x,y,mat)

def ground(img,y0,ores=True):
    px=img.load()
    for y in range(y0,N):
        for x in range(N):
            base='#2e2e38' if (x//4+y//3)%2 else '#34343f'
            if y==y0: base='#4b4b58'
            px[x,y]=hx(base)
    if ores:
        for (x,y,a,b) in [(2,26,'#4fd0c9','#b3fff4'),(25,28,'#e2b738','#fff08a'),(13,29,'#c9354a','#ef6f7f'),(28,25,'#c9354a','#ef6f7f'),(19,26,'#e2b738','#fff08a')]:
            for dx,dy in ((0,0),(1,0),(0,1),(1,1)): px[x+dx,y+dy]=hx(a)
            px[x,y]=hx(b)

def d_pick_sun():
    img=canvas(); vbands(img,['#1a1035','#2a1850','#4a1f62','#7a2a62','#b23f4f','#e0633e'],0,23,dither=False)
    for r,c in [(15,'#f08a3a'),(12.5,'#ffb347'),(10,'#ffd166'),(7.5,'#fff3b0')]: disc(img,15,23,r,c,ymax=22)
    ground(img,23)
    s=S(32); pick(s,hx0=20,hy0=11,L=11,B=3.6); lay=s.render(); paste(img,lay,outline='#120a1e')
    return img

def d_entrance():
    img=canvas(); vbands(img,['#1a1035','#2f1a58','#5a2266','#9a3456','#d9573f','#f28a3a'],0,15,dither=False)
    for r,c in [(13,'#f6a043'),(10.5,'#ffc85a'),(8,'#ffe58c'),(5.5,'#fff6c8')]: disc(img,16,15,r,c,ymax=14)
    px=img.load()
    for y in range(14,N):
        for x in range(N):
            if y==14: c='#7cc04a' if x%5 else '#5fa63c'
            elif y==15: c='#4d8c2f' if (x*7)%3 else '#5fa63c'
            elif y==16: c='#6b4a2e'
            else:
                bx,by=x%6,(y-17)%5
                c='#3d3e46' if (bx==5 or by==4) else ('#6d6f79' if (bx==0 or by==0) else '#585a64')
            px[x,y]=hx(c)
    for y in range(18,N):
        for x in range(11,21):
            t=(y-18)/13
            px[x,y]=mix(hx('#140f16'),hx('#2a1a14'),t)
    for y in range(19,N):
        for x in range(11,21):
            dd=math.hypot(x+.5-16,y+.5-22)
            if dd<7: px[x,y]=mix(px[x,y],hx('#ff9a3c'),.55*(1-dd/7)**1.5)
    def frame(x0,x1,y0,col):
        for x in range(x0,x1+1): px[x,y0]=hx(col)
        for y in range(y0,N):
            px[x0,y]=hx(col); px[x1,y]=hx(col)
    frame(13,18,21,'#4a2f17'); frame(14,17,23,'#3a2412')
    for y in range(26,N):
        k=y-26; l=13-k; r=18+k
        for xx in (l,r):
            if 11<=xx<=20: px[xx,y]=hx('#b8bdc6')
        if y%2==0:
            for x in range(max(11,l+1),min(20,r-1)+1): px[x,y]=hx('#5c3a1b')
    for (x,y,a,b) in [(2,20,'#4fd0c9','#b3fff4'),(27,25,'#e2b738','#fff08a'),(4,28,'#c9354a','#ef6f7f'),(28,18,'#e2b738','#fff08a')]:
        for dx,dy in ((0,0),(1,0),(0,1),(1,1)): px[x+dx,y+dy]=hx(a)
        px[x,y]=hx(b)
    s=S(32)
    s.rect(8,17,10,31,'wood'); s.rect(21,17,23,31,'wood'); s.rect(7,15,24,17,'wood')
    lay=s.render(); paste(img,lay,outline='#1a0f08')
    rows(img,15,18,['.cc.','gOOg','gYOg','.gg.'],{'c':'#25262d','g':'#3a3b44','O':'#ffb23e','Y':'#fff6c8'})
    return img

def d_reset():
    img=canvas(); vbands(img,['#1a1035','#33195a','#6a2462','#b23f4f','#e8703c'],0,N,dither=False)
    px=img.load()
    cx=cy=16
    # ring: from angle -60 (top-right) going counter-clockwise 290 degrees
    for y in range(N):
        for x in range(N):
            d=math.hypot(x+.5-cx,y+.5-cy); a=math.degrees(math.atan2(y+.5-cy,x+.5-cx))%360
            if 10<=d<=13.2 and not (285<a<345):
                px[x,y]=hx('#fff08a') if d<11.2 else (hx('#e2b738') if d<12.4 else hx('#b07a10'))
    # arrowhead at angle ~285 (end of ring, top right), pointing clockwise (towards larger angle)
    ang=math.radians(287); ex,ey=cx+11.6*math.cos(ang), cy+11.6*math.sin(ang)
    tx,ty=-math.sin(ang),math.cos(ang)   # tangent direction of increasing angle
    nx,ny=math.cos(ang),math.sin(ang)
    tip=(ex+tx*5.5,ey+ty*5.5); b1=(ex+nx*4.2,ey+ny*4.2); b2=(ex-nx*4.2,ey-ny*4.2)
    from PIL import ImageDraw
    lay=Image.new('RGBA',(N,N),(0,0,0,0)); ImageDraw.Draw(lay).polygon([tip,b1,b2],fill=hx('#e2b738'))
    paste(img,lay,outline='#3a2205')
    disc(img,16,16,7.5,'#ffb347'); disc(img,16,16,5.5,'#ffe58c')
    s=S(32); pick(s,hx0=18,hy0=14,L=7,B=2.6,handle=(10,22)); paste(img,s.render(),outline='#120a1e')
    return img

if __name__=='__main__':
    for n,f in [('d1_pick_sun',d_pick_sun),('d2_entrance',d_entrance),('d3_reset',d_reset)]:
        im=f(); export(im,f'out_{n}.png'); im.save(f'raw_{n}.png')
