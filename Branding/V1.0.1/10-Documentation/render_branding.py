from pathlib import Path
from PIL import Image, ImageDraw, ImageFont, ImageCms, ImageFilter
import numpy as np
import math
import csv

ROOT=Path("Branding/V1.0.1")
DIRS=['01-Core-Identity','02-Project-Banners','03-Feature-Cards','04-Description-Sections','05-Release-Marketing','06-Wallpapers','07-Affiliate','08-Design-Concepts','09-Previews','10-Documentation']
for item in DIRS:
    (ROOT/item).mkdir(parents=True,exist_ok=True)
FONT=Path('/usr/share/fonts/truetype/artifacts')
ICC=ImageCms.ImageCmsProfile(ImageCms.createProfile('sRGB')).tobytes()
WHITE='#F0F5FA'
SILVER='#A5B4C3'
CYAN='#39E2F9'
RULE='#304954'
TAG='Optimize intelligently. Play smoothly.'
PLATFORM='MINECRAFT JAVA 1.20.1  /  FORGE'
NAME='COMPILIUM'
rows=[]
MARK=[(-.51,-.29),(-.28,-.52),(.29,-.52),(.51,-.30),(.34,-.12),(.20,-.26),(-.16,-.26),(-.25,-.16),(-.25,.16),(-.16,.26),(.20,.26),(.34,.12),(.51,.30),(.29,.52),(-.28,.52),(-.51,.29)]
CHEVRON=[(.02,-.12),(.17,-.12),(.30,0),(.17,.12),(.02,.12),(.15,0)]
ALTS=[
 [(-.51,-.29),(-.30,-.50),(.46,-.50),(.46,-.24),(-.16,-.24),(-.25,-.15),(-.25,.15),(-.16,.24),(.46,.24),(.46,.50),(-.30,.50),(-.51,.29)],
 [(-.53,0),(-.12,-.52),(.21,-.52),(.50,-.25),(.29,-.12),(.12,-.26),(0,-.26),(-.24,0),(0,.26),(.12,.26),(.29,.12),(.50,.25),(.21,.52),(-.12,.52)]
]

def font(size,kind='title'):
    family,name={'title':('space-grotesk','SpaceGrotesk_700Bold.ttf'),
                 'label':('space-grotesk','SpaceGrotesk_400Regular.ttf'),
                 'body':('ibm-plex-sans','IBMPlexSans_400Regular.ttf')}[kind]
    return ImageFont.truetype(str(FONT/family/name),max(8,round(size)))

def plate(w,h,light=(.73,.42),strength=1,seed=7):
    x=np.linspace(0,1,w,dtype=np.float32)[None,:]
    y=np.linspace(0,1,h,dtype=np.float32)[:,None]
    v=np.exp(-((x-light[0])**2*6+(y-light[1])**2*4))*strength
    fog=np.exp(-((x-.12)**2*9+(y-.96)**2*7))
    grain=np.random.default_rng(seed).normal(0,.62,(h,w)).astype(np.float32)
    return Image.fromarray(np.uint8(np.clip(np.stack([8+17*v+2*fog+grain,12+27*v+3*fog+grain,18+34*v+8*fog+grain],2),0,255)))

def txt(d,s,x,y,size,color=WHITE,kind='title',anchor='lt',fit=None):
    f=font(size,kind)
    if fit:
        while d.textlength(s,font=f)>fit and size>9:
            size-=max(1,size*.025);f=font(size,kind)
        assert d.textlength(s,font=f)<=fit,(s,fit)
    d.text((round(x),round(y)),s,font=f,fill=color,anchor=anchor)
    return d.textbbox((round(x),round(y)),s,font=f,anchor=anchor)

def lines(d,strings,x,y,size,step,**kw):
    for j,s in enumerate(strings):
        txt(d,s,x,y+j*step,size,**kw)

def mark(d,x,y,s,variant=0,mono=False):
    shape=MARK if not variant else ALTS[variant-1]
    point=lambda p:[(x+a*s,y+b*s) for a,b in p]
    d.polygon(point(shape),fill=WHITE if mono else CYAN)
    if variant==0:
        d.polygon(point(CHEVRON),fill=WHITE)

def export(im,folder,name,q=94,purpose=''):
    p=ROOT/DIRS[folder]/(name+'.jpg')
    im.save(p,'JPEG',quality=q,subsampling=0,optimize=True,icc_profile=ICC)
    rows.append((p.relative_to(ROOT).as_posix(),*im.size,purpose))

def metal(im,pts,tones,slope=0.31,edge=None):
    x0=max(0,math.floor(min(x for x,y in pts))); x1=min(im.width,math.ceil(max(x for x,y in pts))+1)
    y0=max(0,math.floor(min(y for x,y in pts))); y1=min(im.height,math.ceil(max(y for x,y in pts))+1)
    if x0>=x1 or y0>=y1:return
    x=np.arange(x0,x1,dtype=np.float32)[None,:]
    y=np.arange(y0,y1,dtype=np.float32)[:,None]
    t=(x-x0+(y-y0)*slope)/(max(1,x1-x0)+(y1-y0)*slope)
    v=np.clip(.16+.55*t+.47*np.exp(-((t-.57)*6)**2)+.032*np.sin(x*.73+y*.28)+.013*np.sin(x*1.69+y*.47),0,1)
    shade=np.uint8(np.stack([a+(b-a)*v for a,b in zip(*tones)],2))
    mask=Image.new('L',(x1-x0,y1-y0))
    ImageDraw.Draw(mask).polygon([(x-x0,y-y0) for x,y in pts],fill=255)
    im.paste(Image.fromarray(shade),(x0,y0),mask)
    if edge:
        ImageDraw.Draw(im).line(pts+[pts[0]],fill=edge,width=max(1,round(im.width/1500)),joint='curve')

def sculpture(im,x,y,s,angle=-.23,deep=0.17,layered=True):
    # Supersample small components while keeping large exports memory-bounded.
    span=round(s*1.85); hi=2 if span<1250 else 1
    left=round(x-span*.5);top=round(y-span*.5); box=(left,top,left+span,top+span)
    tile=im.crop(box)
    if hi>1:tile=tile.resize((span*hi,span*hi),Image.Resampling.BICUBIC)
    S=s*hi; c=span*hi/2
    def P(u,v,z):
        return (c+S*(u*math.cos(angle)-v*math.sin(angle)*.80+z*.70),
                c+S*(u*math.sin(angle)+v*math.cos(angle)*.80+z*.49))
    def part(poly,z,depth,front,bright):
        outer=[P(a,b,z) for a,b in poly]
        rear=[P(a,b,z+depth) for a,b in poly]
        for i,(a,b) in enumerate(outer):
            j=(i+1)%len(poly)
            e,f=outer[j]
            if (e-a)*.49-(f-b)*.70 < 0:
                l=10+(i*13)%26
                metal(tile,[outer[i],outer[j],rear[j],rear[i]],((8,11,17),(l,l+15,l+22)),edge='#263944')
        cx,cy=np.mean(poly,axis=0)
        inner=[P(a*.978+cx*.022,b*.978+cy*.022,z-.008) for a,b in poly]
        metal(tile,outer,((8,23,30),bright))
        metal(tile,inner,front,edge='#385660')
    if layered:
        part(MARK,.28,.075,((14,22,30),(37,55,67)),(78,101,113))
        part(MARK,.16,.045,((15,37,46),(46,151,167)),(61,209,228))
    part(MARK,-.055,deep,((15,30,41),(93,133,150)),(68,232,245))
    part(CHEVRON,-.085,.12,((91,109,123),(231,247,252)),(244,254,255))
    if hi>1:tile=tile.resize((span,span),Image.Resampling.LANCZOS)
    im.paste(tile,(left,top))

def motif(im,x,y,r,style,quiet=False):
    d=ImageDraw.Draw(im)
    c='#254450' if quiet else '#385B68'
    light='#316775' if quiet else '#68DCE6'
    sw=max(1,round(r/135))
    def path(points,ink=c,k=1):
        d.line([(x+a*r,y+b*r) for a,b in points],fill=ink,width=max(1,round(sw*k)),joint='curve')
    def orb(a,b,s,ink=light):
        d.ellipse((x+(a-s)*r,y+(b-s)*r,x+(a+s)*r,y+(b+s)*r),outline=ink,width=sw)
    def loop(rad,a,b,ink=c):
        d.arc((x-rad*r,y-rad*r,x+rad*r,y+rad*r),a,b,ink,width=sw)
    if style==0:
        for dx in [-.25,0,.25]:
            loop(1+dx,207,348,light if dx==0 else c);loop(1+dx,26,151)
        for a in [.65,2.5,3.7,5.8]:
            orb(math.cos(a),math.sin(a),.047)
        path([(-.66,.44),(-.19,.44),(.20,-.38),(.62,-.38)],light,2)
    elif style==1:
        for j in range(4):
            a=(j-1.5)*.28
            path([(-.88,a),(-.01,a-.40),(.86,a-.04),(.01,a+.40),(-.88,a)],light if j==1 else c,2 if j==1 else 1)
        for a,b in [(-.88,-.14),(.86,-.18),(.01,.54)]:orb(a,b,.065)
    elif style==2:
        for k in [0,.22,.43]:
            loop(.83+k,205,340,light if k==0 else c)
            loop(.83+k,21,141)
        path([(-.84,.20),(-.57,.20),(-.31,-.21),(-.02,.36),(.23,-.52),(.54,.02),(.93,.02)],light,2)
    elif style==3:
        for j in range(7):
            a=(j-3)*.26
            path([(a,-.57),(a,.57)],c)
            path([(a,-.37+.12*math.sin(j*2)),(a,.18+.16*math.cos(j))],light,6)
        path([(-.92,.66),(.92,.66)])
        path([(-.92,-.66),(.92,-.66)])
    elif style==4:
        for j in range(5):
            a=(j-2)*.24
            path([(-.96,a),(-.55,a),(-.21,a*.31),(.59,a*.31),(.89,a*.31-.2)],light if j==2 else c,2)
            orb(-.96,a,.034)
        orb(.9,-.2,.074)
    elif style==5:
        for j,p in enumerate([-.42,.33,.0]):
            a=(j-1)*.46
            path([(-.86,a),(.86,a)],c,2)
            path([(-.86,a),(p,a)],light,2)
            orb(p,a,.105)
    elif style==6:
        path([(-.90,-.77),(.16,-.77),(.16,.34),(-.90,.34),(-.90,-.77)],c,2)
        path([(-.15,-.38),(.91,-.38),(.91,.73),(-.15,.73),(-.15,-.38)],light,2)
        path([(-.15,.34),(.16,.34),(.16,-.38),(-.15,-.38)],WHITE,2)
    else:
        for u in [.88,.67,.45]:
            path([(-u,-u),(.56*u,-u),(u,-.56*u),(u,u),(-.56*u,u),(-u,.56*u),(-u,-u)],light if u==.45 else c)
        path([(-.29,.09),(-.10,.09),(.02,-.16),(.15,.17),(.32,-.02)],light,2)

def header(d,x,y,u,tag=NAME):
    mark(d,x+12*u,y+12*u,23*u)
    txt(d,tag,x+36*u,y,20*u,SILVER,'label')

def rail(d,x,y,width,h,u):
    d.line([(x,y),(x+width,y)],fill=RULE,width=max(1,int(u)))
    d.line([(x,y),(x+min(width,48*u),y)],fill=CYAN,width=max(1,int(2*u)))
    d.line([(x+width,y),(x+width,y+h)],fill=RULE,width=max(1,int(u)))

def campaign(w,h,mode):
    u=min(w/1600,h/850); tall=h>w*1.07;square=.9<h/w<=1.07
    im=plate(w,h,(.72,.46) if not tall else (.46,.39));d=ImageDraw.Draw(im)
    x=.074*w
    if tall or square:
        art_y=(.385 if tall else .39)*h
        size=min(w*(.49 if tall else .63),h*.49)
        motif(im,w*.53,art_y,size*.65,0,True)
        sculpture(im,w*.52,art_y,size,angle=-.28 if tall else -.11)
        txt(d,'V1.0.1',x,h*(.16 if tall else .09),35*u,CYAN,'label')
        ty=h*(.68 if tall else .72)
        txt(d,NAME,x,ty,w*.115,fit=w*.85)
        txt(d,TAG,x,ty+.105*w,49*u,SILVER,'body',fit=w*.85)
        txt(d,PLATFORM,x,h*(.84 if tall else .91),27*u,SILVER,'label',fit=w*.85)
        rail(d,x,h*(.825 if tall else .885),w*.85,0,u)
        return im
    if mode=='wordmark':
        mark(d,w*.18,h*.5,h*.49)
        txt(d,NAME,w*.29,h*.50,w*.122,anchor='lm',fit=w*.63)
        return im
    is_release=mode in {'hero','announce','wide','compact'}
    art_x=w*(.766 if mode!='announce' else .752);art_y=h*(.52 if mode!='wide' else .55)
    size=min(w*.302,h*(.89 if mode in {'project','github','curse'} else .98))
    motif(im,art_x,art_y,size*.65,1 if mode=='announce' else 0,True)
    sculpture(im,art_x,art_y,size,angle={'hero':-.30,'announce':.08,'wide':-.15,'compact':.12,'github':-.04,'social':.03,'project':-.22,'curse':.10,'lockup':0,'wordmark':0}.get(mode,-.2),layered=mode!='wordmark')
    top=h*(.26 if is_release else .28)
    if is_release:txt(d,'V1.0.1',x,top-h*.115,37*u,CYAN,'label')
    else: header(d,x,top-h*.12,u,'RENDERING & PERFORMANCE')
    txt(d,NAME,x,top,w*.079,fit=w*.53)
    sub=TAG if mode in {'hero','compact','lockup'} else 'Performance, engineered.'
    txt(d,sub,x,top+w*.078,51*u,SILVER,'body',fit=w*.47)
    rail(d,x,h*.766,w*.43,0,u)
    txt(d,PLATFORM,x,h*.805,25*u,SILVER,'label',fit=w*.43)
    return im

for i,(nm,size) in enumerate([('Primary',2048),('Minimal',1024),('400',400)]):
    im=plate(size,size,strength=.48) if i==0 else Image.new('RGB',(size,size),'#080C12')
    if i==0:sculpture(im,size*.5,size*.49,size*.66,angle=-.02,deep=.075,layered=False)
    else:mark(ImageDraw.Draw(im),size*.5,size*.5,size*.63)
    export(im,0,'Compilium-Logo-'+nm,purpose='Permanent emblem')

for n,w,h,m in [('Wordmark-Horizontal',2400,800,'wordmark'),('Brand-Lockup',1920,1080,'lockup')]:
    export(campaign(w,h,m),0,'Compilium-'+n,purpose='Identity lockup')

im=plate(2400,1600,(.28,.47),.75);d=ImageDraw.Draw(im)
header(d,155,106,1.6);txt(d,'Visual identity',155,238,130)
sculpture(im,595,830,675,-.16)
rail(d,1250,490,950,850,1.8)
txt(d,'COMPILIUM',1250,550,122,fit=900)
txt(d,TAG,1250,708,44,SILVER,'body')
txt(d,'SPACE GROTESK  /  IBM PLEX SANS',1250,850,31,SILVER,'label')
for k,color in enumerate(['#080C12','#202C38','#39E2F9','#F0F5FA']):
    x=1250+k*224
    d.rectangle((x,1040,x+182,1160),fill=color,outline=RULE,width=2)
    txt(d,color,x,1182,30,SILVER,'label')
txt(d,'SoumyajitXD',155,1400,40,SILVER,'label')
export(im,0,'Compilium-Brand-Identity',purpose='Brand reference board')

for n,w,h,m in [('V1.0.1-Hero',2560,1440,'hero'),('Project-Banner',1920,640,'project'),('CurseForge-Header',1600,600,'curse'),('GitHub-Header',1600,500,'github'),('GitHub-Social-Preview',1280,640,'social'),('Release-Announcement',1920,1080,'announce')]:
    export(campaign(w,h,m),1,'Compilium-'+n,92 if h<=640 else 95,'Project banner or release artwork')

FEATURES=[
 ('Adaptive-Engine',['Adaptive','optimization'],['Uses gameplay context to guide supported','adjustments when adaptive controls are enabled.']),
 ('Rendering',['Integrated','rendering'],['An Embeddium-derived renderer','built into Compilium.']),
 ('Performance-HUD',['Performance','HUD'],['See FPS and frame-time diagnostics','while you play.']),
 ('Frame-Pacing',['Frame-time','awareness'],['Inspect frame delivery over time.','Average FPS tells only part of the story.']),
 ('Optimization',['Runtime','optimization'],['Targets avoidable work in rendering,','visibility checks and particle processing.']),
 ('Customization',['Performance','controls'],['Set performance targets, choose presets','and tune graphics preferences.']),
 ('Compatibility',['Built for','Forge'],['Minecraft Java Edition 1.20.1.','Designed for client-side installation.']),
 ('Local-Intelligence',['Local','decision-making'],['The adaptive engine uses gameplay','observations and feedback on your device.'])
]
for k,(name,title,copy) in enumerate(FEATURES):
    im=plate(1600,900,(.76,.52),.78,seed=k+22);d=ImageDraw.Draw(im)
    header(d,107,87,1.1)
    rail(d,107,173,1386,540,1.1)
    lines(d,title,107,254,100,102,fit=780)
    lines(d,copy,109,528,38,51,color=SILVER,kind='body',fit=685)
    motif(im,1173,445,223,k)
    txt(d,'CONCEPT ILLUSTRATION',1173,770,18,SILVER,'label',anchor='mt')
    export(im,2,'Compilium-Feature-'+name,purpose='Feature explainer')

for k,name in enumerate(['Overview','Features','Adaptive-Engine','Performance','Compatibility','Requirements','Installation','Credits']):
    im=plate(1600,320,(.82,.53),.65,seed=k+32);d=ImageDraw.Draw(im)
    mark(d,119,160,66)
    d.line((191,93,191,227),fill=RULE,width=2)
    txt(d,name.replace('-',' '),235,155,82,anchor='lm',fit=805)
    motif(im,1300,160,106,[7,1,0,2,6,5,4,3][k])
    export(im,3,'Compilium-Section-'+name,91,'CurseForge description heading')

for n,w,h,m in [('Square',1080,1080,'square'),('Portrait',1080,1350,'portrait'),('Story',1080,1920,'story'),('Widescreen',1920,1080,'wide'),('Compact-Banner',1200,628,'compact')]:
    export(campaign(w,h,m),4,'Compilium-V1.0.1-'+n,94,'Release campaign layout')

for k,(n,w,h) in enumerate([('4K',3840,2160),('QHD',2560,1440),('FHD',1920,1080),('Mobile',1440,2560),('Ultrawide',3440,1440)]):
    mobile=k==3
    x=w*(.52 if mobile else [.67,.71,.65,.52,.69][k])
    y=h*(.52 if mobile else .50)
    im=plate(w,h,(x/w,y/h),.77,seed=k+42)
    s=min(w*.66,h*.62) if mobile else h*.70
    motif(im,x,y,s*.72,0,True)
    sculpture(im,x,y,s,angle=[-.29,-.24,-.18,-.17,-.05][k])
    if not mobile:
        txt(ImageDraw.Draw(im),NAME,w*.08,h*.83,h*.059,WHITE,'label')
    export(im,5,'Compilium-Wallpaper-'+n,95,'Wallpaper with open icon space')

for k,name in enumerate(['Chamfer-and-Chevron','Block-C','Faceted-Aperture']):
    im=plate(1320,960,(.53,.38),.5);d=ImageDraw.Draw(im)
    header(d,85,73,1)
    mark(d,660,422,440,k)
    txt(d,name.replace('-',' '),660,740,55,anchor='mt')
    txt(d,'SELECTED' if k==0 else 'ALTERNATIVE',660,828,22,CYAN,'label',anchor='mt')
    export(im,7,'Compilium-Concept-'+name,purpose='Emblem exploration')

im=Image.new('RGB',(1360,680),'#141F2A');d=ImageDraw.Draw(im)
header(d,63,54,1);txt(d,'Small-size emblem proof',62,111,51)
primary=Image.open(ROOT/DIRS[0]/'Compilium-Logo-Minimal.jpg')
for s,x in [(32,110),(64,272),(128,473),(400,949)]:
    y=410
    im.paste(primary.resize((s,s),Image.Resampling.LANCZOS),(x-s//2,y-s//2))
    txt(d,f'{s} × {s}',x,634,24,SILVER,'label',anchor='mt')
export(im,8,'Compilium-Logo-Scale-Proof',purpose='Native-size emblem inspection')

def sheet(indices,name,title):
    files=[r for r in rows if any(r[0].startswith(DIRS[j]+'/') for j in indices)]
    w=1600; cell=474; step=292
    im=Image.new('RGB',(w,190+math.ceil(len(files)/3)*step),'#101923');d=ImageDraw.Draw(im)
    header(d,57,42,1.12);txt(d,title,57,89,63)
    for i,(rel,_,__,___) in enumerate(files):
        x=57+i%3*507;y=184+i//3*step
        d.rectangle((x,y,x+cell,y+244),fill='#080C12',outline='#304954')
        item=Image.open(ROOT/rel);item.thumbnail((cell-4,240),Image.Resampling.LANCZOS)
        im.paste(item,(x+(cell-item.width)//2,y+(244-item.height)//2))
        txt(d,Path(rel).stem.removeprefix('Compilium-'),x,y+252,23,SILVER,'label',fit=cell)
    export(im,8,name,93,'Contact sheet')

sheet([0,1,7],'Compilium-Contact-Identity-and-Banners','Identity & project banners')
sheet([2,3],'Compilium-Contact-Features-and-Sections','Features & description sections')
sheet([4,5,6],'Compilium-Contact-Campaign-and-Wallpapers','Campaign & wallpapers')
with open('.image-index.csv','w',newline='') as f:
    writer=csv.writer(f); writer.writerow(('path','width','height','purpose'));writer.writerows(sorted(rows))
