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
adb(f'shell am start -n {P}/.MainActivity -a android.intent.action.VIEW -d "https://m.youtube.com/results?search_query=big+buck+bunny"')
time.sleep(30); shot('search'); state('search')
print('CLICK',js("(()=>{let a=[...document.querySelectorAll('a[href*=\"/watch\"]')][0];if(!a)return 'none';a.click();return a.href})()"))
time.sleep(15); shot('watch'); state('watch'); log('watch')
js("(()=>{let v=document.querySelector('video');v&&v.play()})()"); time.sleep(5); shot('watch2')
W,H=1080,2400
adb('shell input swipe 540 450 560 1300 500'); time.sleep(2); shot('swiped'); time.sleep(8); shot('swiped-later'); state('swiped'); log('swipe')
adb(f'shell am force-stop {P}')
adb(f'shell am start -n {P}/.MainActivity -a android.intent.action.VIEW -d "https://m.youtube.com/results?search_query=big+buck+bunny"')
time.sleep(20)
js("(()=>{let a=[...document.querySelectorAll('a[href*=\"/watch\"]')][0];a&&a.click()})()"); time.sleep(15)
adb('shell input keyevent 4'); time.sleep(2); shot('back'); time.sleep(8); shot('back-later'); state('back'); log('back')
adb('shell input keyevent 3'); time.sleep(4); shot('home'); log('home')
