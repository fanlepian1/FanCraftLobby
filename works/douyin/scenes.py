"""Procedural miniatures. The positive Z axis faces the viewer."""
from math import sin, cos, pi, exp
import ctypes as ct
import random
from pathlib import Path
from PIL import Image
import numpy as np

CACHE = Path(__file__).resolve().parents[2] / "cache" / "douyin"
raster = ct.CDLL(str(CACHE / 'render.dll')).render
raster.argtypes = [ct.c_void_p, ct.c_int, ct.c_void_p, ct.c_int, ct.c_int] + [ct.c_float]*4
raster.restype = None
navy, ink, white, ivory = 0x273965, 0x152245, 0xf1f5ff, 0xffe6af
mint, teal, gold, orange, red = 0x28e5be, 0x118d99, 0xffbf32, 0xf48134, 0xf44754
blue, violet, lilac = 0x4185ff, 0x8055ec, 0xc58aff
leaf, lime, bark = 0x42ab61, 0x83d44d, 0x94503c
stone, slate, ice = 0x98b1dc, 0x53668e, 0xc4e2f8
boxes = []


def sat(t):
    return max(0, min(t, 1))


def pop(t):
    return 1-exp(-8*t)*cos(9*t) if t > 0 else 0


def box(x, y, z, w, h, d, col, glow=0, roll=0, yaw=0):
    c,s = cos(roll),sin(roll)
    u,v = cos(yaw),sin(yaw)
    boxes.append((x,y,z, c*u*w/2,s*w/2,-c*v*w/2, -s*u*h/2,c*h/2,s*v*h/2,
                  v*d/2,0,u*d/2,col,glow))


def robot(x,y,z,c,t,size=1,back=False):
    wave = sin(6*t+x+z)
    y += .12*max(0,wave)*size
    def b(a,j,k,w,h,d,col,light=0):
        box(x+a*size,y+j*size,z+(-k if back else k)*size,w*size,h*size,d*size,col,light)
    for s in (-1,1):
        b(.145*s,.115,.05*s*wave,.21,.22,.27,navy)
        b(.328*s,.46+.08*wave*s,0,.135,.29,.20,c)
        b(.135*s,.94,.305,.074,.133,.045,mint,.85)
    b(0,.405,0,.5,.45,.32,c)
    b(0,.89,0,.719,.54,.534,c)
    b(0,.906,.277,.583,.315,.05,ink)
    b(0,.48,.168,.16,.069,.04,white)
    b(0,1.217,0,.05,.124,.055,ink)
    b(0,1.29,0,.135,.124,.135,gold,.3)


def crowd(t,q):
    rng = random.Random(16)
    colors = [mint,gold,red,blue,lilac,white,orange]
    for i in range(10):
        for j in range(5):
            x,z = (i-4.5)*1.14,(j-2)*1.54
            box(x,-.17,z,1.135,.33,1.53,[ice,white][(i+j)%2])
            box(x,-.465,z,1.128,.22,1.51,blue)
            box(x,-.695,z,1.128,.23,1.51,navy)
            delay = rng.uniform(0,.76)
            robot(x,.03+(1-pop((t+.05-delay)*1.5))*1.64,z,rng.choice(colors),t+i*j,1.22)
            if j==4 and i%2==0:
                box(x,-.45,z+.772,.75,.066,.022,mint,1)
    return 14.65-.38*q, -.52+.84*q, .59+.28*q, .7


def rack(t,q):
    for i in range(3):
        y = (i-1)*1.6+(1-pop(t*1.55-.14*i))*.86
        box(0,y,0,6.12,1.24,4.15,navy)
        box(0,y+.55,0,6.34,.3,4.42,white)
        box(0,y-.57,0,6.3,.18,4.36,slate)
        box(0,y,2.1,5.77,.81,.06,ink)
        for j in range(9):
            box(-2.45+j*.31,y,2.153,.13,.55,.055,slate)
        for j in range(3):
            box(1.38+j*.51,y,2.16,.29,.29,.08,[gold,mint,mint][j] if (int(t*7)+i+j)%6 else teal,.68)
        for s in (-1,1):
            for j in range(8):
                box(s*3.08,y,-1.35+.39*j,.06,.59,.17,ink)
            box(s*3.1,y,1.69,.15,.84,.31,mint,.4)
    for i in range(12):
        x=(i-5.5)*.415
        h=.45+(.5+.5*sin(t*5-i*.65))*.7+.07*i
        box(x,2.3+h/2,0,.28,h,.45,gold if i>8 else mint,.33)
    return 10.5-.8*q, -.7+.47*q, .34+.09*sin(4*q),.55


def tree(x,y,z,s,kind=0):
    box(x,y+.88*s,z,.42*s,1.74*s,.42*s,bark)
    colors = [(leaf,lime,0xb1e854),(0xda4982,0xff8db5,0xffbdca)][kind]
    for i,(r,h) in enumerate([(1.87,1.43),(1.56,2.05),(.98,2.58)]):
        box(x,h*s+y,z,r*s,.71*s,r*s,colors[i])
        if i==1:
            for sign in (-1,1):
                box(x+sign*.91*s,y+1.82*s,z+.17*s,.5*s,.65*s,.85*s,colors[1])


def island(t,sakura=False):
    rng=random.Random(112)
    for a in range(-5,6):
        for b in range(-4,5):
            if a*a/34+b*b/23>1.04: continue
            h=.62+rng.random()*.93+1.4*max(0,1-abs(a)/5-abs(b)/4)
            box(a,-.3-h*.5,b,.997,h,.997,rng.choice([slate,navy,0x435688,0x576391]))
            box(a,-.32,b,.991,.39,.99,rng.choice([bark,0xb86240]))
            route=abs(a)<=1 or (abs(a)<=3 and abs(b)<=1)
            box(a,-.11,b,.991,.29,.99,rng.choice([ice,white,0xe0e4e7] if route else [lime,leaf,0x87cf50]))
            if abs(a)>1 and b>1 and rng.random()<.55:
                box(a,.21,b,.074,.42,.09,leaf)
                box(a,.48,b,.285,.23,.27,rng.choice([red,ivory,gold]))
    for x,z,s in [(-4,-1,1.45),(4,-.6,1.24),(-3.6,2.1,.74),(3.4,2.4,.59)]:
        tree(x,0,z,s,int(sakura))
    for x,z in [(-2,4),(2,4),(-5,1),(5,1)]:
        box(x,.57,z,.22,1.13,.22,bark)
        box(x,1.29,z,.51,.55,.51,gold,.6)
        box(x,1.62,z,.64,.15,.64,navy)
    for x in [-2,2]:
        for j in range(3):
            box(x+.32*(j-1),-1.58,4.38,.31,2.9+.4*sin(t*4+j),.29,0x38bce9,.27)
            box(x+.32*(j-1),-3.35-(j*.68+t*2)%1.15,4.38,.17,.31,.18,mint,.47)


def glyph(y,z,s,col):
    for j,row in enumerate(['11111','10000','11110','10000','10000']):
        for i,ch in enumerate(row):
            if ch=='1':
                box((i-2)*s,y+(2-j)*s,z,s*1.015,s*1.015,.19,col,.36)


def lobby(t,q):
    island(t)
    for x in (-2.32,2.32):
        for y,w,h,c in [(.36,1.5,.72,slate),(1,1.17,.65,white),(2.8,1,3.12,ice),
                        (4.08,1.22,.45,blue),(4.54,1.52,.67,white),(4.95,1.6,.21,gold),
                        (5.27,1.76,.44,teal),(5.68,1.27,.4,mint),(6.07,.77,.4,teal)]:
            box(x,y,-.7,w,h,w,c)
        box(x,6.99,-.7,.105,1.7,.105,bark)
        for j in range(6):
            box(x+(j+.5)*.206,7.33-.08*sin(t*5-j),-.7,.208,.67-.05*j,.075,red)
        box(x,2.66,-.14,.54,2.25,.14,teal)
        box(x,3.46,-.04,.28,.28,.14,gold,.24,pi/4)
    box(0,3.86,-.7,4.4,.74,1.22,white)
    box(0,4.37,-.7,4.74,.37,1.44,blue)
    box(0,4.67,-.7,4.5,.24,1.53,gold)
    box(0,4.37,.11,1.99,1.99,.23,navy,0,pi/4)
    glyph(4.36,.31,.25,gold)
    for j in range(11):
        box((j-5)*.345,1.76,-.89,.348,3.48,.19,[teal,0x31cfdb,0x48e8dc][int(t*5+j/2)%3],.31)
    robot(-.75,.04,2.68,orange,t,1.37)
    robot(.92,.04,1.92,blue,t+2,1.34)
    for j in range(12):
        box(sin(j*31+t)*1.4,(j*.76+t*1.1)%3.53,.03,.095,.1,.1,ivory,1,pi/4)
    return 15.35-q*1.48, -.6+q*.89, .4-.17*q,1.91


def compass(t,q):
    # Stepped enamel rim and moving north needle.
    for a in range(-12,13):
        for b in range(-12,13):
            r=(a*a+b*b)**.5
            if r>12.5:continue
            color=navy if r>11.85 else gold if r>10.6 else ivory if r>10 else ink
            if r<10 and r>7.5 and (a*b==0 or abs(a)==abs(b)):
                color=mint if b<0 else white
            box(a,b,0,1.003,1.003,2.3 if r>10 else 1.51,color)
    box(0,13.3,0,3.2,1.91,1.67,orange)
    for i in range(4):
        box(1.97*cos(i*pi/2),16+1.93*sin(i*pi/2),0,4.7 if i%2 else .79,.79 if i%2 else 4.7,1.12,gold)
    angle=1.02-2.1*pop(t*1.1)+.38*sin(t*5)
    for sign in [-1,1]:
        for i in range(10):
            w=5-i//2
            box(-sign*i*sin(angle),sign*i*cos(angle),1.54,w,1.02,.94,red if sign==1 else ice,0,angle)
    box(0,0,2.44,3.1,3.1,1.16,gold,0,pi/4)
    box(0,0,3.11,1.27,1.27,.27,white,.7,pi/4)
    return 37+3*sin(q*pi),.64-1.22*q,.15+.09*sin(t*3),2+.54*sin(t*4)


def portals(t,q):
    for side,c,accent in [(-1,mint,teal),(1,lilac,violet)]:
        x=side*3.37
        for a in range(-2,3):
            for b in range(-1,4):
                box(x+a,-.37,b,.996,.72,.991,slate)
                box(x+a,.005,b,.996,.19,.994,white if abs(a)<2 else accent)
        for a in [-1,1]:
            for j in range(6):
                box(x+a*2,j+.53,0,1,.972,1,navy if j%2 else ink)
                box(x+a*2,j+.53,.51,.31,.62,.06,c,.57)
        for j in range(-2,3):
            box(x+j,5.87,0,.986,.72,1.22,accent)
            box(x+j,6.32,0,.986,.21,1.22,c,.45)
        for i in range(-4,5):
            for j in range(16):
                light=.28+.33*sin(t*4+j*.51+i*i*.17)
                box(x+i/3,j/3+.28,-.25,.34,.341,.21,c if abs(i)>2 else accent,light)
        for j in range(20):
            box(x+1.33*sin(j*301+t),(j*.68+t*1.6)%5.5,.19,.1,.1,.1,white,.76,pi/4)
        p=sat((t-.31-(side+1)*.47)/1.36)
        if p<1:
            robot(x,.12+.1*abs(sin(14*t)),3.01-3.24*p,gold if side==-1 else red,t,1.72*min(1,(1-p)*6),True)
        box(x,5.83,.73,1.38,1.38,.32,navy,0,pi/4)
        box(x,5.83,1,.72,.72,.32,gold,.5,pi/4)
    return 14.8-.6*q,-.26+.49*q,.34-.13*q,2.59


def pagoda(t,q):
    island(t,True)
    for k in range(3):
        y=k*2.21-1.63*(1-pop(t*1.6-.23*k))
        w=5.48-k*1.14
        box(0,y+.82,-.61,w,1.61,w*.71,ivory)
        for j in (-1,1):
            for z in [-.61+w*.36,-.61-w*.36]:
                box(j*w*.48,y+.91,z,.29,1.82,.3,red)
            box(j*w*.29,y+.93,w*.36-.61,.61,.88,.15,bark)
            box(j*w*.29,y+.93,w*.36-.48,.38,.62,.11,gold,.57)
        box(0,y+.71,w*.36-.52,.83,1.42,.18,red)
        for j in range(3):
            box(0,y+1.68+.29*j,-.61,w+1.29-j*.88,.32,w*.71+1.4-j*.69,[navy,teal,0x265377][j])
        for sign in [-1,1]:
            x=sign*(w*.5+.52)
            box(x,y+1.96,-.61,.57,.48,w*.71+1.43,navy)
            box(x,y+1.33,w*.36-.12,.39,.55,.39,red,.39)
            box(x,y+1.04,w*.36-.12,.19,.17,.19,gold)
    for j in range(4):
        box(0,7.07+j*.36,-.61,1.9-.54*j,.38,1.84-.54*j,gold if j>1 else navy)
    for j in range(45):
        box(5.1*sin(j*37+t*.6),8-(j*3.52+2*t)%8,2*sin(j)+2.4,.19,.115,.135,0xffa2bb,.3,j+t*3)
    return 15.6-1.29*q,.72-.99*q,.38-.15*q,2.02


def terminal(t,q):
    box(0,0,0,7.84,5.26,1.37,slate)
    box(0,0,.46,7.92,5.17,.91,ice)
    box(0,.12,.95,7.33,4.31,.15,ink)
    box(0,2.01,1.08,7.33,.55,.18,navy)
    for i,c in enumerate((red,gold,mint)):
        box(-3.25+.47*i,2.01,1.2,.24,.24,.12,c,.24)
    for i in range(-4,5):
        box(-1.1-abs(i)*.27,i*.27-.17,1.14,.41,.31,.25,mint,.6)
    if t%.5<.36:
        box(.27,-1.24,1.14,1.67,.34,.23,gold,.51)
    box(0,-3,0,2.23,1.1,.84,slate)
    box(0,-3.63,0,4.9,.32,2.37,ice)
    robot(2.66,-3.79,2.43,orange,t,2.24)
    return 11.4-q,.47-.66*q,.23-.08*q,-.55


def draw_model(index,t,q,scale=1):
    boxes.clear()
    span,yaw,pitch,cy=[crowd,rack,lobby,compass,portals,pagoda,terminal,lobby][index](t,q)
    if index==7:
        yaw=-.38+q*.72
    geo=np.asarray(boxes,dtype=np.float32)
    img=np.zeros((1160,1080,4),np.uint8)
    raster(geo.ctypes.data,len(boxes),img.ctypes.data,1080,1160,span/scale,yaw,pitch,cy)
    return Image.fromarray(img)
