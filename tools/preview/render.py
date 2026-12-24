import json,base64,sys,glob,os
from playwright.sync_api import sync_playwright
R=os.path.dirname(os.path.abspath(__file__)); S=R+'/../../app/src/main/assets/shaders/'
sh={os.path.basename(f):open(f).read() for f in glob.glob(S+'*')}
fr=json.load(open(sys.argv[2]+'.json')); bg=sys.argv[1]; out=sys.argv[2]; W=int(sys.argv[3]) if len(sys.argv)>3 else 432; q=sys.argv[4] if len(sys.argv)>4 else 'high'
os.makedirs(out,exist_ok=True); [os.remove(f) for f in glob.glob(out+'/*.png')]
html=open(R+'/preview.html').read()
with sync_playwright() as p:
    b=p.chromium.launch(args=['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader','--ignore-gpu-blocklist'])
    pg=b.new_page(viewport={'width':W,'height':W*16//9}); pg.on('console',lambda m:print('JS',m.text)); pg.on('pageerror',lambda m:print('ERR',m))
    pg.set_content(html)
    pg.evaluate('a=>init(...a)',[sh,'data:image/png;base64,'+base64.b64encode(open(bg,'rb').read()).decode(),W,W*16//9,q])
    for f in fr:
        d=pg.evaluate('f=>draw(f)',f); open(f"{out}/{f['n']}.png",'wb').write(base64.b64decode(d.split(',')[1]))
