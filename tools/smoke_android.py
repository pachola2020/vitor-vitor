"""Android 14 emulator + local fixture. Production APK is built separately.
No real accounts, cookies or game automation. Fixture is compiled as .lab only."""
import pathlib,re,subprocess,time,xml.etree.ElementTree as ET
import http.server,threading,json,urllib.parse,socket,os,statistics,base64,hashlib
PKG='com.duascontas.pokeidle.lab'
LABEL=os.environ.get('PERF_LABEL','default')
OUT=pathlib.Path('smoke-results')/LABEL;OUT.mkdir(parents=True,exist_ok=True)
PERF={}
LOCK=threading.Lock();beats={};NAV={};violations=[];server=None
metrics={};connections={}
class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self,*args):pass
    def do_GET(self):
        q=urllib.parse.urlparse(self.path);p=urllib.parse.parse_qs(q.query);slot=p.get('slot',[''])[0]
        if slot not in ('1','2','3','4','9'):
            self.send_response(204);self.end_headers();return
        if q.path=='/ws':
            key=self.headers.get('Sec-WebSocket-Key')
            if not key:self.send_error(400);return
            accept=base64.b64encode(hashlib.sha1((key+'258EAFA5-E914-47DA-95CA-C5AB0DC85B11').encode()).digest()).decode()
            self.protocol_version='HTTP/1.1'
            self.send_response(101);self.send_header('Upgrade','websocket');self.send_header('Connection','Upgrade');self.send_header('Sec-WebSocket-Accept',accept);self.end_headers()
            with LOCK:connections[slot]=connections.get(slot,0)+1
            self.connection.settimeout(3)
            try:
                for i in range(600):
                    data=str(i).encode();self.wfile.write(bytes([129,len(data)])+data);self.wfile.flush();time.sleep(1)
            except (OSError,ConnectionError):pass
            return
        if q.path=='/beat':
            with LOCK:
                if self.headers.get('Cookie','').split(';')[0]!=f'account={slot}' or p.get('stored',[''])[0]!=slot:violations.append((slot,self.headers.get('Cookie'),p.get('stored')))
                beats[slot]=beats.get(slot,0)+1
                metrics[slot]={'ws':int(p.get('ws',['0'])[0]),'frames':int(p.get('frames',['0'])[0]),'visibility':p.get('visible',[''])[0]}
            self.send_response(204);self.end_headers();return
        with LOCK:NAV[slot]=NAV.get(slot,0)+1
        # Same artificial cold document delay in both lab variants, no game data.
        time.sleep(1.25)
        html=f"""<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><style>body{{background:#14263b;color:#fff;font:18px sans-serif;padding:18px}}input{{font-size:18px;width:90%}}</style><h2>Conta {slot}</h2><p>Laboratório: sessão e armazenamento independentes.</p><input id=txt placeholder='Teste de teclado'><p id=clock></p><canvas id=scene style="width:100%;height:140px"></canvas><script>
        const id='{slot}'; if(!localStorage.slot)localStorage.slot=id; document.cookie='account='+id+';path=/';
        let wsCount=0,frames=0;const ws=new WebSocket('ws://'+location.host+'/ws?slot='+id);ws.onmessage=()=>wsCount++;
        async function beat(){{document.getElementById('clock').textContent=new Date().toLocaleTimeString();try{{await fetch('/beat?slot='+id+'&stored='+encodeURIComponent(localStorage.slot)+'&ws='+wsCount+'&frames='+frames+'&visible='+document.visibilityState,{{cache:'no-store'}})}}catch(e){{}}}}
        beat();setInterval(beat,1000);
        // Neutral graphics workload, not a game client: one canvas at the viewport resolution.
        const cv=document.getElementById('scene'),ctx=cv.getContext('2d');let last=0;
        function paint(t){{if(t-last>33){{frames++;last=t;let r=cv.getBoundingClientRect(),w=Math.max(1,Math.round(r.width*devicePixelRatio)),h=Math.max(1,Math.round(r.height*devicePixelRatio));if(cv.width!==w||cv.height!==h){{cv.width=w;cv.height=h}}ctx.fillStyle='#203b55';ctx.fillRect(0,0,w,h);for(let i=0;i<30;i++){{ctx.fillStyle=i%2?'#60a5fa':'#fbbf24';ctx.fillRect((i*53+t*.06)%w,(i*17)%h,12,12)}}}}requestAnimationFrame(paint)}}requestAnimationFrame(paint);
        </script>""".encode()
        self.send_response(200);self.send_header('Content-Type','text/html; charset=utf-8');self.send_header('Cache-Control','no-store');self.send_header('Content-Length',str(len(html)));self.end_headers();self.wfile.write(html)
class Server(http.server.ThreadingHTTPServer):
    allow_reuse_address=True
def start_server():
    global server
    server=Server(('0.0.0.0',8765),Handler);threading.Thread(target=server.serve_forever,daemon=True).start()
def stop_server():
    global server
    if server:server.shutdown();server.server_close();server=None
def snapshot():
    with LOCK:return dict(beats)
def all_advanced(before):return all(snapshot().get(str(i),0)>before.get(str(i),0) for i in range(1,5))
def adb(*args):
    p=subprocess.run(['adb',*args],text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
    if p.returncode:raise RuntimeError('adb '+str(args)+': '+p.stdout)
    return p.stdout
def shell(*args):return adb('shell',*map(str,args))
def wait_for(fn,label,timeout=70):
    end=time.monotonic()+timeout;last=None
    while time.monotonic()<end:
        try:
            last=fn()
            if last:return last
        except Exception as e:last=str(e)
        time.sleep(1)
    raise AssertionError(f'{label}: {last}')
def screenshot(name):
    (OUT/(name+'.png')).write_bytes(subprocess.check_output(['adb','exec-out','screencap','-p']))
def windows():
    dump=shell('dumpsys','window','windows');(OUT/'windows.txt').write_text(dump);out={}
    for part in re.split(r'(?m)^\s*Window #\d+ Window\{',dump)[1:]:
        first=part.splitlines()[0];m=re.search(r'PokeIdle (Conta [12349]|Painel)\}',first)
        if not m:continue
        key=m.group(1);attrs=re.search(r'mAttrs=\{([^\n]*(?:\n(?!\s*m[A-Z])[^\n]*)*)',part);a=attrs.group(0) if attrs else part
        al=re.search(r'alpha=([0-9.]+)',a);alpha=float(al.group(1)) if al else 1.0
        frame=re.search(r'\bframe=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]',part,re.I) or re.search(r'mFrame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]',part)
        shown=re.search(r'isOnScreen=(true|false)',part);on_screen=not shown or shown.group(1)=='true'
        out[key]=(alpha,tuple(map(int,frame.groups())) if frame else None,on_screen)
    return out
def visible(w):return {k for k,v in w.items() if v[0]>.01 and v[2]}
def expect(names):
    def check():
        w=windows();return w if visible(w)==set(names) else None
    return wait_for(check,'visible '+str(names),30)
def pids():
    d=shell('ps','-A');out={}
    for l in d.splitlines():
        for i in range(1,5):
            if l.rstrip().endswith(PKG+f':conta{i}'):out[i]=int(l.split()[1])
    return out
def tap(x,y):shell('input','tap',round(x),round(y))
def root_button(text):
    shell('uiautomator','dump','/sdcard/window.xml');x=shell('cat','/sdcard/window.xml')
    for n in ET.fromstring(x).iter('node'):
        if n.attrib.get('text')==text:
            p=list(map(int,re.findall(r'\d+',n.attrib['bounds'])));tap((p[0]+p[2])/2,(p[1]+p[3])/2);return True
    return False
def at(w,key):
    f=w[key][1]
    if not f:raise AssertionError('Window frame absent: '+str(w))
    return f
def tab(w,key,i):
    l,t,r,b=at(w,key);tap(l+(r-l)*(i-.5)/4,t+20*DENSITY)
def toolbar(w,key,from_right):
    l,t,r,b=at(w,key);tap(r-(from_right*34+3)*DENSITY,t+61*DENSITY)
def measure(label):
    values=[]
    for _ in range(3):
        w=windows()
        areas={k:(v[1][2]-v[1][0])*(v[1][3]-v[1][1]) for k,v in w.items() if k.startswith('Conta') and v[1]}
        m=shell('dumpsys','meminfo');(OUT/f'mem-{label}-{len(values)}.txt').write_text(m)
        block=m.split('Total PSS by process:',1)[-1].split('Total PSS by OOM adjustment:',1)[0]
        app=0;web=0;seen=[]
        for line in block.splitlines():
            q=re.search(r'([\d,]+)K:\s+([^\(]+?)\s+\(pid\s+(\d+)',line)
            if not q:continue
            kb=int(q.group(1).replace(',',''));name=q.group(2).strip()
            if name==PKG or name.startswith(PKG+':'):app+=kb;seen.append(name)
            elif 'webview:sandboxed_process' in name.lower():web+=kb
        if not app:
            # Android variants may format the all-process summary differently.
            for pid in pids().values():
                d=shell('dumpsys','meminfo',pid);q=re.search(r'TOTAL PSS:\s*([\d,]+)',d)
                if q:app+=int(q.group(1).replace(',',''))
        cpu=shell('dumpsys','cpuinfo');(OUT/f'cpu-{label}-{len(values)}.txt').write_text(cpu)
        pcpu=0.0;wcpu=0.0
        for line in cpu.splitlines():
            q=re.match(r'\s*([0-9.]+)%\s+\d+/([^: ]+(?::[^: ]+)?):',line)
            if not q:continue
            name=q.group(2)
            if name==PKG or name.startswith(PKG+':'):pcpu+=float(q.group(1))
            elif 'webview:sandboxed_process' in name.lower():wcpu+=float(q.group(1))
        values.append({'pixels':sum(areas.values()),'areas':areas,'app_pss_kb':app,'webview_renderer_pss_kb':web,'app_cpu_percent':pcpu,'renderer_cpu_percent':wcpu})
        time.sleep(2)
    PERF[label]={'samples':values,'median_pixels':statistics.median(x['pixels'] for x in values),'median_app_pss_kb':statistics.median(x['app_pss_kb'] for x in values),'median_renderer_pss_kb':statistics.median(x['webview_renderer_pss_kb'] for x in values),'median_app_cpu_percent':statistics.median(x['app_cpu_percent'] for x in values),'median_renderer_cpu_percent':statistics.median(x['renderer_cpu_percent'] for x in values)}
    print('BENCH',LABEL,label,json.dumps(PERF[label]),flush=True)
    (OUT/'performance.json').write_text(json.dumps(PERF,indent=2))
def run():
    shell('logcat','-c')
    shell('wm','size','720x1600');shell('wm','density','280')
    adb('install','-r',os.environ.get('APK_PATH','app/build/outputs/apk/debug/app-debug.apk'))
    shell('appops','set',PKG,'SYSTEM_ALERT_WINDOW','allow')
    shell('pm','grant',PKG,'android.permission.POST_NOTIFICATIONS')
    shell('am','start','-n',PKG+'/com.duascontas.pokeidle.MainActivity')
    wait_for(lambda:root_button('Abrir as quatro contas'),'launch panel')
    original=wait_for(lambda:(pids() if len(pids())==4 else None),'4 account processes')
    w=expect(['Conta 1']);wait_for(lambda:all_advanced({}),'4 WebViews sending isolated heartbeats',60);screenshot('01-conta1')
    print('PASS 4 isolated WebViews heartbeats',snapshot(),flush=True)
    def startup_logs():
        raw=shell('logcat','-d','-s','PanelStartup:I','*:S')
        return raw if len(set(re.findall(r'page id=(\d+) t=',raw)))>=4 else None
    logs=wait_for(startup_logs,'four page-finished callbacks',25)
    (OUT/'startup.log').write_text(logs)
    events=[]
    for line in logs.splitlines():
        m=re.search(r'(begin|bind|create|window|page|release) id=(\d+)(?: reason=(\w+))? t=(\d+)',line)
        if m:events.append(dict(kind=m[1],id=int(m[2]),reason=m[3],t=int(m[4])))
    binds={e['id']:e['t'] for e in events if e['kind']=='bind'}
    pages={e['id']:e['t'] for e in events if e['kind']=='page'}
    assert len(binds)==len(pages)==4,(binds,pages,logs)
    origin=min(binds.values())
    peak=max(sum(binds[i]<=t<pages[i] for i in binds) for t in binds.values())
    startup=dict(first_page_ms=pages[1]-origin,all_pages_ms=max(pages.values())-origin,peak_concurrent_loads=peak,events=events)
    if LABEL=='staged':assert peak==1,startup
    (OUT/'startup.json').write_text(json.dumps(startup,indent=2))
    print('STARTUP',LABEL,json.dumps(startup),flush=True)
    for i in (2,3,4,1,4):
        key=next(iter(visible(w)));tab(w,key,i);w=expect([f'Conta {i}'])
        assert pids()==original,'process restarted on switching'
    screenshot('02-quatro-abas');print('PASS switch tabs',flush=True)
    for alpha in (.5,.25,1.0):
        toolbar(w,'Conta 4',3.5)
        def op():
            n=windows();return n if abs(n.get('Conta 4',(0,None))[0]-alpha)<.02 and visible(n)=={'Conta 4'} else None
        w=wait_for(op,'opacity '+str(alpha),10)
    print('PASS opacity',flush=True)
    # Reconnection after a main frame fails: simulate local server unreachable, not game.
    before_nav=dict(NAV);stop_server();toolbar(w,'Conta 4',2.5);time.sleep(6)
    start_server();wait_for(lambda:NAV.get('4',0)>before_nav.get('4',0),'retry when server returns',25)
    print('PASS main-frame retry',flush=True)
    before=snapshot()
    toolbar(w,'Conta 4',1.5);w=expect(['Painel']);assert pids()==original
    screenshot('03-bolinha')
    # Android Settings can explicitly hide overlays for safety. Do not evade the OS.
    shell('am','start','-a','android.settings.SETTINGS');time.sleep(2)
    screenshot('04-configuracao-protegida')
    shell('input','keyevent','3')
    w=expect(['Painel']);screenshot('04-tela-inicial')
    # Prove all four continue executing their own page while the single bubble is visible.
    b=snapshot();time.sleep(12);assert all_advanced(b),(b,snapshot())
    assert not violations,violations
    print('PASS minimized four heartbeats and isolation',b,snapshot(),flush=True)
    # Compare the same four live sessions with economy enabled / disabled / enabled.
    # No real-game access; all measurements on the isolated local fixture.
    def change_eco(enabled):
        shell('am','start','-n',PKG+'/com.duascontas.pokeidle.MainActivity')
        wait_for(lambda:root_button('Economia gráfica em segundo plano'),'economy switch',15)
        shell('input','keyevent','3')
        expect(['Painel'])
        time.sleep(4)
        raw=shell('logcat','-d','-s','PanelEco:I','*:S')
        last={}
        for account,value in re.findall(r'id=(\d+) paused=(true|false)',raw):last[account]=value
        assert all(last.get(str(i))==str(enabled).lower() for i in range(1,5)),last
    def metric_snapshot():
        with LOCK:return {k:dict(v) for k,v in metrics.items()}
    def sample_eco(label):
        time.sleep(4)
        b=snapshot();m=metric_snapshot();nav=dict(NAV);ws=dict(connections)
        start=time.monotonic();cpu=[]
        for i in range(6):
            time.sleep(5)
            raw=shell('dumpsys','cpuinfo');(OUT/f'eco-{label}-{i}.txt').write_text(raw)
            vals=[]
            for line in raw.splitlines():
                q=re.match(r'\s*([0-9.]+)%\s+\d+/([^: ]+(?::[^: ]+)?):',line)
                if q and (q[2]==PKG or q[2].startswith(PKG+':') or 'webview:sandboxed_process' in q[2].lower()):vals.append(float(q[1]))
            cpu.append(sum(vals))
        end=metric_snapshot();elapsed=time.monotonic()-start
        out={'seconds':elapsed,'cpu_samples':cpu,'cpu_median':statistics.median(cpu),'heartbeats':{str(i):snapshot().get(str(i),0)-b.get(str(i),0) for i in range(1,5)},'ws_messages':{str(i):end[str(i)]['ws']-m[str(i)]['ws'] for i in range(1,5)},'frames':{str(i):end[str(i)]['frames']-m[str(i)]['frames'] for i in range(1,5)},'visibility':{str(i):end[str(i)]['visibility'] for i in range(1,5)}}
        # At least one application message every ~3 seconds, not merely a live process.
        assert min(out['heartbeats'].values())>=elapsed/3,out
        assert min(out['ws_messages'].values())>=elapsed/3,out
        assert dict(NAV)==nav and dict(connections)==ws and pids()==original,(nav,NAV,ws,connections)
        assert all(x>0 for x in cpu),cpu
        print('ECO',label,json.dumps(out),flush=True)
        return out
    # Default is OFF. Opt-in remains available; long minimized run verifies same live sessions.
    tests={'off':sample_eco('off')}
    change_eco(True)
    tests['on1']=sample_eco('on1')
    change_eco(False)
    tests['off2']=sample_eco('off2')
    (OUT/'economy.json').write_text(json.dumps(tests,indent=2))
    w=expect(['Painel'])
    print('PASS same four sessions, WS traffic and timers with both modes',flush=True)
    l,t,r,bb=at(w,'Painel');tap((l+r)/2,(t+bb)/2)
    w=expect(['Conta 4']);assert pids()==original
    screenshot('05-restaurado');print('PASS minimized and four alive',snapshot(),flush=True)
    before=metric_snapshot()['4']['frames']
    wait_for(lambda:metric_snapshot()['4']['frames']>before+10,'foreground rendering resumes',15)
    assert pids()==original
    print('PASS rendering resumes without session replacement',flush=True)
    # Rapid repeated restore cycle, followed by simulated isolated worker death.
    for _ in range(3):
        nav=dict(NAV)
        toolbar(w,'Conta 4',1.5);w=expect(['Painel'])
        l,t,r,bb=at(w,'Painel');tap((l+r)/2,(t+bb)/2)
        w=expect(['Conta 4']);assert pids()==original and dict(NAV)==nav
    print('PASS repeated bubble restore without reload',flush=True)
    # Android test only: terminate one worker under our own debuggable lab uid.
    nav=dict(NAV);before=snapshot();victim=original[2]
    shell('run-as',PKG,'kill','-9',victim)
    def recovered():
        now=pids()
        return now if len(now)==4 and now[2]!=victim and NAV.get('2',0)>nav.get('2',0) else None
    recovered_pids=wait_for(recovered,'isolated worker 2 recovery',60)
    assert all(recovered_pids[i]==original[i] for i in (1,3,4)),(original,recovered_pids)
    assert all(NAV.get(str(i),0)==nav.get(str(i),0) for i in (1,3,4)),(nav,NAV)
    wait_for(lambda:all_advanced(before),'all sessions active after one process death',30)
    print('PASS one worker death recovered without restarting other three',flush=True)
    # Capture bounded event-only records, including controller ACK.
    for slot in (0,1,2,3,4):
        raw=shell('run-as',PKG,'cat',f'files/session-diag-{slot}.txt')
        (OUT/f'diag-{slot}.txt').write_text(raw)
    assert 'visible confirmed' in (OUT/'diag-0.txt').read_text()
    assert (OUT/'diag-2.txt').read_text().count('worker created')>=2
    toolbar(w,'Conta 4',.5)
    wait_for(lambda:not any(k.startswith('Conta') or k=='Painel' for k in windows()),'close panel',20)
    (OUT/'result.txt').write_text('PASS: four separate PIDs and cookie/localStorage stores, tab switching, opacity, retry, one bubble, home screen (respecting Android protected screens), four heartbeats continue when minimized, same tab restored, close. Production game login not tested.\n')
    print((OUT/'result.txt').read_text(),flush=True)
DENSITY=280/160
start_server()
try:run()
finally:
    (OUT/'heartbeats.json').write_text(json.dumps({'beats':snapshot(),'navigation':NAV,'violations':violations},indent=2))
    try:(OUT/'logcat.txt').write_text(shell('logcat','-d','-t','1000'))
    except Exception:pass
    stop_server()
    try:adb('uninstall',PKG)
    except Exception:pass
