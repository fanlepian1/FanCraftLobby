"""Compose, preview and encode a 24-second portrait film from the repository root."""
from functools import lru_cache
import multiprocessing as mp
import random
import subprocess
import sys
from math import cos, sin, pi
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter
from scenes import CACHE, draw_model, sat, pop

W,H,FPS = 1080,1920,30
SCORE_RATE = 49200
CUTS = tuple(round(t*48000/SCORE_RATE*FPS)/FPS for t in (0,3,6.5,9.5,12,15,18,21)) + (24,)
INK, SNOW, LEMON, MINT = '#101a4e','#fffdf5','#ffdb4b','#6affde'
CH, EN, NUM, CODE = 'msyhbd.ttc','arialbd.ttf','DINNextLTPro-Bold.ttf','consolab.ttf'
PALS = [
    ('#0d1545','#2254c6','#53b6fe','#142e78','#091032'),
    ('#080c2f','#263992','#7073ed','#211d69','#090d2e'),
    ('#0a214d','#1075c2','#43ddd8','#11557f','#0a153f'),
    ('#171340','#4642be','#a58cff','#38276c','#130d34'),
    ('#0a1343','#2a44a3','#609ffa','#192e78','#0c0f36'),
    ('#261345','#8d4789','#ffb895','#873f77','#1e123e'),
    ('#061b43','#055182','#2bc2cd','#103866','#09122d'),
    ('#0a1743','#2445ae','#5fbfff','#183276','#080d2c')
]


@lru_cache(None)
def font(style,size):
    return ImageFont.truetype('C:/Windows/Fonts/'+style,size)


@lru_cache(160)
def lettering(s,style,size,color,stroke,shadow):
    f = font(style,size)
    x0,y0,x1,y1 = f.getbbox(s,stroke_width=stroke)
    pad=20
    a=Image.new('RGBA',(x1-x0+pad*2,y1-y0+pad*2+shadow))
    d=ImageDraw.Draw(a)
    if shadow:
        d.text((pad-x0,pad-y0+shadow),s,font=f,fill=INK,stroke_width=stroke+3,stroke_fill=INK)
        d.text((pad-x0,pad-y0),s,font=f,fill=INK,stroke_width=stroke+3,stroke_fill=INK)
    d.text((pad-x0,pad-y0),s,font=f,fill=color,stroke_width=stroke,stroke_fill=color)
    return a.crop(a.getbbox())


def paste(im,layer,x,y):
    im.paste(layer,(round(x-layer.width/2),round(y-layer.height/2)),layer)


def title(im,parts,y,size,t=2,style=CH,limit=930,shadow=8):
    # Treat highlighted words and units as a single centered line.
    letters=[]
    for part in parts:
        msg,c,*alt=part
        fs=alt[0] if alt else style
        n=alt[1] if len(alt)>1 else size
        letters.append(lettering(msg,fs,n,c,max(0,int(n*.018)),shadow))
    gap=int(size*(.043 if style==EN else .113))
    width=sum(a.width for a in letters)+gap*(len(parts)-1)
    scale=min(1,limit/width)*(.89+.11*pop((t+.02)*2.1))
    if t<0:return
    x=540-scale*width/2
    for a in letters:
        if abs(scale-1)>.003:
            a=a.resize((round(a.width*scale),round(a.height*scale)),Image.Resampling.LANCZOS)
        paste(im,a,x+a.width/2,y+(1-pop(t*1.7))*43)
        x+=a.width+gap*scale


@lru_cache(2)
def sky(idx):
    cols=np.array([[int(c[i:i+2],16) for i in (1,3,5)] for c in PALS[idx]])
    row=np.linspace(0,1,H)
    rgb=np.stack([np.interp(row,[0,.285,.496,.746,1],v) for v in cols.T],axis=1)
    x=np.linspace(-1,1,W,dtype='float32')
    glow=np.maximum(0,1.0-((row[:,None]-.46)*2.28)**2-x**2*.86)
    a=rgb[:,None,:]*(.88+.12*glow[:,:,None])+glow[:,:,None]**3*np.array([28,25,19])
    a+=np.random.default_rng(45).normal(0,.81,(H,W,1))
    return Image.fromarray(a.clip(0,255).astype('uint8'))


@lru_cache(16)
def cloud(k):
    rng=random.Random(k)
    im=Image.new('RGBA',(540,200))
    d=ImageDraw.Draw(im)
    for x,y,w in [(0,133,520),(47,88,401),(104,57,222),(202,16,167),(342,95,135)]:
        d.rectangle((x,y,x+w,171),fill='#b8d9ff')
        d.rectangle((x,y,x+w,y+30),fill='#fffaff')
    for i in range(8):
        x=rng.randrange(4,19)*23
        d.rectangle((x,166,x+45,187),fill='#b8d9ff')
    return im


def background(idx,time):
    im=sky(idx).copy()
    d=ImageDraw.Draw(im,'RGBA')
    rng=random.Random(591)
    for j in range(110):
        x=rng.randrange(W)
        y=(rng.randrange(H)-time*rng.randrange(6,45))%H
        r=rng.randrange(2,6)
        a=round((109+93*sin(j+time*4))*(1 if 400<y<1380 else .45))
        d.rectangle((x-r,y-r,x+r,y+r),(233,255,255,a))
        if j%5==0:
            d.rectangle((x-r*.42,y-3*r,x+r*.42,y+3*r),(255,255,219,a))
            d.rectangle((x-3*r,y-r*.42,x+3*r,y+r*.42),(255,255,219,a))
    for j,(x,y,s,opacity) in enumerate([(-70,618,.91,105),(1040,522,.72,98),
                (20,1118,.67,131),(1080,1040,1,119),(-5,1290,1.3,52),(1039,1265,.88,68),
                (200,792,.34,62),(875,688,.32,75)]):
        a=cloud(j).resize((int(540*s),int(200*s)),Image.Resampling.NEAREST)
        a.putalpha(a.getchannel('A').point(lambda v:v*opacity//255))
        paste(im,a,x+66*sin(time*.63+j),y+11*sin(time*1.6+j))
    return im


def brand(im,i):
    d=ImageDraw.Draw(im)
    for j,row in enumerate(['11111','10000','11110','10000','10000']):
        for k,b in enumerate(row):
            if b=='1':
                x,y=68+10*k,108+10*j
                d.rectangle((x,y,x+9,y+9),LEMON)
    d.text((137,132),'FanCraftLobby',font=font(EN,43),anchor='lm',fill=SNOW)
    d.text((994,132),['模拟压测','模拟压测','功能示意','功能示意','功能示意','地图示意','本地体验','项目下载'][i],
           font=font(CH,33),anchor='rm',fill='#cde9ff')


def captions(im,i,t,cover):
    def line(parts,y,n,delay=0,**kwargs):
        title(im,parts,y,n,2 if cover else t-delay,**kwargs)
    def sub(parts,y=1440,n=63,delay=.15):
        line(parts,y,n,delay,shadow=5,limit=889)
    def note(s,y=1546,n=39,delay=.31):
        line([(s,'#e3efff')],y,n,delay,shadow=3,limit=900)
    if i==0:
        line([('50',LEMON,NUM,179),('人挤进大厅',SNOW)],384 if cover else 303,115)
        line([('要占多少',SNOW),('内存？',LEMON)],556 if cover else 475,125)
        sub([('Minecraft',SNOW,EN,63),('群组服',SNOW),('实测',LEMON)],1395,64,0)
        note('50 个模拟玩家持续交互 30 分钟',1506,45,0)
    elif i==1:
        line([('232.18',LEMON,NUM,197),('MiB',SNOW,NUM,105)],315,144)
        line([('大厅满载峰值 RSS',SNOW)],471,63,0,shadow=5)
        sub([('全程峰值',SNOW),('249.84 MiB',LEMON,NUM,71)],1414,57)
        note('v1.0.0  ·  Debian 13  ·  视距 3  ·  满载 30 分钟',1518,38)
        note('仅计大厅进程，不含代理、子服和客户端',1585,36)
    elif i==2:
        line([('FanCraft',SNOW),('Lobby',LEMON)],311,132,style=EN)
        line([('MC Java 群组服的独立大厅',SNOW)],463,63,.08,shadow=5)
        sub([('玩家从',SNOW),('Velocity',LEMON,EN,66),('进入大厅',SNOW)],1482,60)
    elif i==3:
        line([('右键',SNOW),('指南针',LEMON)],306,131)
        line([('打开大厅菜单',SNOW)],448,80,.09)
        sub([('点',SNOW),('大厅向导',LEMON),('也能打开',SNOW)],1472,65)
    elif i==4:
        line([('想玩哪个服？',SNOW)],315,116)
        line([('在菜单里直接选',LEMON)],474,88,.05)
        sub([('生存服',MINT),('  /  ',SNOW,EN,68),('模组服',LEMON)],1370,79,0)
        note('原有的 Paper 和 Fabric 子服都能保留',1505,44)
    elif i==5:
        line([('大厅地图',SNOW)],284,100)
        line([('不用重建',LEMON)],429,116,.05)
        sub([('导入已有的',SNOW),('Java 版地图',LEMON)],1482,65)
        note('大厅只读加载地图副本',1590,43)
    elif i==6:
        line([('想先试试？',SNOW)],296,117)
        line([('本地就能跑',LEMON)],457,102,.06)
        sub([('--local',LEMON,CODE,90),('启动内置广场',SNOW)],1402,63)
        note('本地体验无需 Velocity 或子服',1526,47)
    else:
        line([('FanCraft',SNOW),('Lobby',LEMON)],320,136,style=EN)
        line([('给你的群组服加个大厅',SNOW)],462,66,.06,shadow=5)
        sub([('去 GitHub 搜索',SNOW)],1432,58,0)
        line([('fanlepian1/FanCraftLobby',LEMON)],1540,73,0,style=EN,limit=790,shadow=5)


def frame(number,cover=False):
    time=number/FPS
    i=max(j for j,c in enumerate(CUTS[:-1]) if c<=time)
    t=time-CUTS[i]
    q=t/(CUTS[i+1]-CUTS[i])
    im=background(i,time)
    zoom=[.968,.91,.864,.877,.93,.822,.94,.822][i]
    model=draw_model(i,t,q,zoom*(1-.18*(1-pop(t*1.84)) if i else zoom))
    y=[951,935,925,968,922,936,928,911][i]+8*sin(time*pi*2)
    # Soft light under the floating models.
    mask=model.getchannel('A').resize((135,145)).filter(ImageFilter.GaussianBlur(6))
    mask=mask.point(lambda x:x*52//255).resize(model.size)
    pos=(0,round(y-model.height/2))
    im.paste('#153781',(*pos,1080,pos[1]+1160),mask)
    paste(im,model,540,y)
    brand(im,i)
    captions(im,i,t,cover)
    if not cover:
        # Two-frame pixel streaks at hard cuts, leaving the incoming type visible.
        dt=min(abs(time-c) for c in CUTS[1:-1])
        if dt<.1:
            d=ImageDraw.Draw(im,'RGBA')
            for j in range(28):
                length=(1-dt*10)*(60+113*(1+sin(j*377)))
                x=0 if j%2 else W-length
                d.rectangle((x,70*j,x+length,70*j+70),(160,255,255,104))
    return im


def sheet():
    board=Image.new('RGB',(4*324,2*576))
    for i,c in enumerate(CUTS[:-1]):
        a=frame(round((c+1.33)*FPS))
        board.paste(a.resize((324,576),Image.Resampling.LANCZOS),(324*(i%4),576*(i//4)))
    board.save(CACHE/'sheet.jpg',quality=96)
    frame(74,True).save(CACHE/'FanCraftLobby-cover.png')


def render_frame(n):
    return frame(n).tobytes()


def movie(track):
    # Reprise the central four bars, retaining the final musical hit and decay.
    fx=('[1:a]asplit[a][b];[a]atrim=end=12.02,asetpts=PTS-STARTPTS[a0];'
        '[b]atrim=start=3.98:end=16.6,asetpts=PTS-STARTPTS[b0];'
        f'[a0][b0]acrossfade=d=0.04,asetrate={SCORE_RATE},aresample=48000,'
        'volume=3.5dB,afade=t=out:st=23.65:d=0.35,apad,atrim=end=24[m]')
    cmd=['ffmpeg','-loglevel','error','-y','-f','rawvideo','-pix_fmt','rgb24',
         '-s','1080x1920','-r',str(FPS),'-i','-','-i',track,'-filter_complex',fx,
         '-map','0:v','-map','[m]','-vf','scale=out_color_matrix=bt709,format=yuv420p',
         '-colorspace','bt709','-color_primaries','bt709','-color_trc','bt709',
         '-c:v','libx264','-preset','fast','-threads','5','-crf','16','-g','60',
         '-c:a','aac','-b:a','256k','-movflags','+faststart',str(CACHE/'FanCraftLobby.mp4')]
    with mp.Pool(5) as pool,subprocess.Popen(cmd,stdin=subprocess.PIPE) as proc:
        for start in range(0,24*FPS,30):
            for pixels in pool.imap(render_frame,range(start,start+30)):
                proc.stdin.write(pixels)
            print(start//FPS+1,flush=True)
        proc.stdin.close()
        if proc.wait():
            raise RuntimeError('encoding failed')


if __name__=='__main__':
    sheet()
    if len(sys.argv)>1:
        movie(sys.argv[1])
