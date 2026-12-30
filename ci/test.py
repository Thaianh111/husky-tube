import subprocess, time, json, os, urllib.request, websocket
os.makedirs('out',exist_ok=True)
P='com.vtastudio.huskytube'
def sh(c,**k):
    try: return subprocess.run(c,shell=True,capture_output=True,timeout=60,**k)
    except Exception as e: print('ERR',c,e)
def adb(c): return sh('adb '+c)
n=0
def shot(name):
    global n; n+=1
    r=adb('exec-out screencap -p')
    if r: open(f'out/{n:02d}-{name}.png','wb').write(r.stdout)
def pages():
    pid=adb(f'shell pidof {P}').stdout.decode().strip()
    adb(f'forward tcp:9222 localabstract:webview_devtools_remote_{pid}')
    try: return json.load(urllib.request.urlopen('http://127.0.0.1:9222/json',timeout=10))
    except Exception as e: print('pages err',e); return []
def js(expr,i=0):
    ps=[p for p in pages() if p.get('type')=='page']
    if i>=len(ps): return 'nopage'
    try:
        ws=websocket.create_connection(ps[i]['webSocketDebuggerUrl'],timeout=15,suppress_origin=True)
        ws.send(json.dumps({'id':1,'method':'Runtime.evaluate','params':{'expression':expr,'returnByValue':True,'userGesture':True}}))
        while True:
            m=json.loads(ws.recv())
            if m.get('id')==1: ws.close(); return m['result'].get('result',{}).get('value',m)
    except Exception as e: return 'jserr '+str(e)
STATE='''JSON.stringify({url:location.href,cls:document.documentElement.className,vids:[...document.querySelectorAll('video')].map(v=>{let r=v.getBoundingClientRect(),c=[],e=v;while(e&&e!==document.body){let q=e.getBoundingClientRect();c.push(e.tagName+'#'+e.id+'.'+(e.className||'').toString().slice(0,60)+'['+[q.left,q.top,q.width,q.height].map(Math.round)+'] '+getComputedStyle(e).position);e=e.parentElement}return {p:v.paused,t:v.currentTime,rs:v.readyState,chain:c}}),ak:!!document.getElementById('vta-webak'),txt:document.body.innerText.slice(0,200),iw:innerWidth,ih:innerHeight})'''
def state(tag):
    for i,p in enumerate([p for p in pages() if p.get('type')=='page']):
        print('STATE',tag,i,js(STATE,i),flush=True)
def log(tag):
    r=adb('logcat -d -s VTATEST:I AndroidRuntime:E chromium:E'); print('LOG',tag,r.stdout.decode(errors='replace')[-3500:],flush=True); adb('logcat -c')
print(adb('install -r app/build/outputs/apk/release/app-release.apk').stdout)
print(adb('shell dumpsys webviewupdate').stdout.decode()[:400])
print(adb('shell wm size').stdout, adb('shell wm density').stdout)
adb(f'shell pm grant {P} android.permission.POST_NOTIFICATIONS')
adb('logcat -c')

def start(u):
    adb(f'shell am force-stop {P}'); adb('logcat -c')
    adb(f'shell am start -n {P}/.MainActivity -a android.intent.action.VIEW -d "{u}"')
TT="""(()=>{try{document.createElement('div').innerHTML='<b>x</b>';return 'innerHTML OK'}catch(e){return 'innerHTML BLOCKED '+e}})()"""
HD="""JSON.stringify({webak:!!document.getElementById('vta-webak'),css:!!document.getElementById('vta-css'),logo:[...document.querySelectorAll('ytm-home-logo,.mobile-topbar-header-content a,header a,ytm-mobile-topbar-renderer a')].map(e=>e.outerHTML.slice(0,200)),hdr:(document.querySelector('ytm-mobile-topbar-renderer,header')||{outerHTML:'none'}).outerHTML.slice(0,1500)})"""
def info(tag):
    print('STATE TT',tag,js(TT),flush=True); print('STATE HD',tag,js(HD),flush=True)

ERR="""JSON.stringify({err:window.__e||null,lastPlay:window.__lastPlay,vta:!!window.VTA,init:!!window.__vtaInit,visible:[...document.querySelectorAll('*')].filter(e=>/youtube/i.test(e.getAttribute('aria-label')||'')).map(e=>e.outerHTML.slice(0,160)).slice(0,6)})"""

start('https://m.youtube.com/'); time.sleep(25)
def openmock():
    start('https://m.youtube.com/?vtamock=1'); time.sleep(7)
    js("document.getElementById('go').click()"); time.sleep(4)
T="(()=>{let v=document.querySelector('video');return location.pathname+' paused='+v.paused+' t='+v.currentTime.toFixed(1)})()"
def times(tag):
    print('STATE T',tag,[js(T,i) for i in range(len([p for p in pages() if p.get('type')=='page']))],flush=True)


T="(()=>{let v=document.querySelector('video');return location.pathname+' paused='+v.paused+' t='+v.currentTime.toFixed(1)+' resize='+(window.__rs||0)+' '+innerWidth+'x'+innerHeight+(document.hidden?' HIDDEN':'')})()"
D="window.__vtaDump&&__vtaDump().split('\\n').join(' ; ')"
def dump(tag):
    for i in range(len([p for p in pages() if p.get('type')=='page'])): print('STATE DUMP',tag,i,js(D,i),flush=True)
def pauseall():
    for i in range(len([p for p in pages() if p.get('type')=='page'])): js("document.querySelector('video').pause()",i)
openmock(); times('watch')
adb('shell input tap 67 336'); time.sleep(4); shot('mini'); times('mini')
pauseall(); time.sleep(3); times('mini-sau-khi-trang-tu-dung')
adb('shell input swipe 700 2000 300 1200 400'); time.sleep(1); shot('mini-keo')
adb('shell input tap 300 1130'); time.sleep(2); shot('sau-tap')
adb('shell input keyevent 3'); time.sleep(5); shot('mini-home'); times('mini-home')
adb('shell input keyevent 26'); time.sleep(8); times('mini-home-tat-man')
adb('shell input keyevent 26'); time.sleep(1); adb('shell input keyevent 82'); time.sleep(3); shot('mo-man')
adb(f'shell am start -n {P}/.MainActivity'); time.sleep(4); shot('mini-ve-app'); times('mini-ve-app'); dump('A')
openmock(); adb('shell input keyevent 3'); time.sleep(5); shot('home'); times('home')
adb('shell input keyevent 26'); time.sleep(8); times('home-tat-man')
adb('shell input keyevent 26'); time.sleep(1); adb('shell input keyevent 82'); time.sleep(3)
adb(f'shell am start -n {P}/.MainActivity'); time.sleep(4); shot('home-ve-app'); times('home-ve-app')
adb('shell input keyevent 26'); time.sleep(20); times('tat-man-trong-app'); 
adb('shell input keyevent 26'); time.sleep(1); adb('shell input keyevent 82'); time.sleep(3); shot('mo-lai')
adb('shell input keyevent 3'); time.sleep(4)
b=adb("shell dumpsys activity activities").stdout.decode(errors='replace')
import re
m=[l for l in b.splitlines() if 'pinned' in l and 'Rect(' in l][:2]; print('STATE PIN',m)
r=re.search(r'Rect\((\d+), (\d+) - (\d+), (\d+)\)',' '.join(m))
if r:
    x1,y1,x2,y2=map(int,r.groups()); adb(f'shell input tap {(x1+x2)//2} {(y1+y2)//2}'); time.sleep(1); shot('pip-menu')
    b=adb("shell dumpsys activity activities").stdout.decode(errors='replace'); r=re.search(r'Rect\((\d+), (\d+) - (\d+), (\d+)\)',' '.join([l for l in b.splitlines() if 'pinned' in l and 'Rect(' in l][:2])) or r
    x1,y1,x2,y2=map(int,r.groups()); adb(f'shell input tap {x2-50} {y1+50}'); time.sleep(4); shot('pip-dong'); times('pip-dong')
dump('B'); log('end')
print('STATE CRASH',adb('logcat -d -b crash').stdout.decode(errors='replace')[-900:].replace('\n',' | '))
