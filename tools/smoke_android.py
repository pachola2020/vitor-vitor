"""Smoke on a clean Android 14 emulator. No real accounts or credentials."""
import pathlib,re,subprocess,time,xml.etree.ElementTree as ET
PKG='com.duascontas.pokeidle'
OUT=pathlib.Path('smoke-results');OUT.mkdir(exist_ok=True)
def adb(*args):return subprocess.check_output(['adb',*args],text=True,stderr=subprocess.STDOUT)
def shell(*args):return adb('shell',*map(str,args))
def wait_for(fn,label,timeout=70):
    end=time.monotonic()+timeout
    last=None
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
    dump=shell('dumpsys','window','windows')
    (OUT/'windows.txt').write_text(dump)
    out={}
    # Each Window block is independent; title assigned by the app.
    for part in re.split(r'(?m)^\s*Window #\d+ Window\{',dump)[1:]:
        first=part.splitlines()[0]
        m=re.search(r'PokeIdle (Conta [12349]|Painel)\}',first)
        if not m:continue
        key=m.group(1)
        attrs=re.search(r'mAttrs=\{([^\n]*(?:\n(?!\s*m[A-Z])[^\n]*)*)',part)
        a=attrs.group(0) if attrs else part
        al=re.search(r'alpha=([0-9.]+)',a)
        alpha=float(al.group(1)) if al else 1.0
        frame=re.search(r'\bframe=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]',part,re.I)
        if not frame:frame=re.search(r'mFrame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]',part)
        out[key]=(alpha,tuple(map(int,frame.groups())) if frame else None)
    return out
def visible(w):return {k for k,v in w.items() if v[0]>.01}
def expect(names):
    def check():
        w=windows()
        return w if visible(w)==set(names) else None
    return wait_for(check,'visible '+str(names),30)
def pids():
    d=shell('ps','-A')
    out={}
    for l in d.splitlines():
        for i in range(1,5):
            if l.rstrip().endswith(PKG+f':conta{i}'):out[i]=int(l.split()[1])
    return out
def tap(x,y):shell('input','tap',round(x),round(y))
def root_button(text):
    shell('uiautomator','dump','/sdcard/window.xml')
    x=shell('cat','/sdcard/window.xml')
    for n in ET.fromstring(x).iter('node'):
        if n.attrib.get('text')==text:
            p=list(map(int,re.findall(r'\d+',n.attrib['bounds'])))
            tap((p[0]+p[2])/2,(p[1]+p[3])/2);return True
    return False
def at(w,key):
    f=w[key][1]
    if not f:raise AssertionError('Window frame absent: '+str(w))
    return f
def tab(w,key,i):
    l,t,r,b=at(w,key);tap(l+(r-l)*(i-.5)/4,t+20*DENSITY)
def toolbar(w,key,from_right):
    l,t,r,b=at(w,key);tap(r-(from_right*34+3)*DENSITY,t+61*DENSITY)
shell('wm','size','1080x2400');shell('wm','density','360');DENSITY=360/160
adb('install','-r','app/build/outputs/apk/debug/app-debug.apk')
shell('appops','set',PKG,'SYSTEM_ALERT_WINDOW','allow')
shell('pm','grant',PKG,'android.permission.POST_NOTIFICATIONS')
shell('am','start','-n',PKG+'/.MainActivity')
wait_for(lambda:root_button('Abrir as quatro contas'),'launch panel')
original=wait_for(lambda:(pids() if len(pids())==4 else None),'4 account processes')
w=expect(['Conta 1']);screenshot('01-conta1')
for i in (2,3,4,1):
    key=next(iter(visible(w)));tab(w,key,i);w=expect([f'Conta {i}'])
    assert pids()==original,'process restarted on switching'
screenshot('02-quatro-abas')
# Transparency 100 -> 50 -> 25 -> 100.
for alpha in (.5,.25,1.0):
    toolbar(w,'Conta 1',3.5)
    def op():
        n=windows();return n if abs(n.get('Conta 1',(0,None))[0]-alpha)<.02 and visible(n)=={'Conta 1'} else None
    w=wait_for(op,'opacity '+str(alpha),10)
# Minimize from Account 1, check the unique bubble and untouched processes.
toolbar(w,'Conta 1',1.5);w=expect(['Painel']);assert pids()==original
screenshot('03-bolinha')
shell('am','start','-a','android.settings.SETTINGS')
time.sleep(3);w=expect(['Painel']);screenshot('04-outro-app')
l,t,r,b=at(w,'Painel');tap((l+r)/2,(t+b)/2)
w=expect(['Conta 1']);assert pids()==original
screenshot('05-restaurado')
toolbar(w,'Conta 1',.5)
wait_for(lambda:not any(k.startswith('Conta') or k=='Painel' for k in windows()),'close panel',20)
(OUT/'result.txt').write_text('PASS: four separate PIDs, tab switch, opacity, single bubble, other app, restore, close. No real game login tested.\n')
print((OUT/'result.txt').read_text())
