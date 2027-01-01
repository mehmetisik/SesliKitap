import re,sys,os,urllib.request,xml.etree.ElementTree as E
from concurrent.futures import ThreadPoolExecutor
R=['https://repo1.maven.org/maven2/','https://dl.google.com/dl/android/maven2/'];D=sys.argv[1]
def al(p):
    for r in R:
        try: return urllib.request.urlopen(r+p,timeout=60).read()
        except urllib.error.HTTPError: pass
    return None
def pom(g,a,v):
    b=al(f"{g.replace('.','/')}/{a}/{v}/{a}-{v}.pom")
    return E.fromstring(re.sub(rb'xmlns="[^"]+"',b'',b,count=1)) if b else None
gor={};sira=[('org.robolectric','robolectric','4.14.1'),('junit','junit','4.13.2')]
while sira:
    yeni=[]
    with ThreadPoolExecutor(8) as x: P=list(x.map(lambda t:pom(*t),sira))
    for (g,a,v),p in zip(sira,P):
        gor.setdefault((g,a),(v,p is not None and (p.findtext('packaging') or 'jar')))
        if p is None: continue
        pr={e.tag:e.text for e in (p.find('properties') if p.find('properties') is not None else [])}
        pr.update({'project.version':v,'project.groupId':g})
        dm={(d.findtext('groupId'),d.findtext('artifactId')):d.findtext('version') for d in p.findall('dependencyManagement/dependencies/dependency')}
        for d in p.findall('dependencies/dependency'):
            f=lambda s:re.sub(r'\$\{([^}]+)\}',lambda m:pr.get(m[1],m[0]),s or '')
            k=(f(d.findtext('groupId')),f(d.findtext('artifactId')));w=f(d.findtext('version') or dm.get(k)).strip('[]').split(',')[0]
            if d.findtext('scope') in ('test','provided','system') or d.findtext('optional')=='true' or not w or '$' in w or k in gor: continue
            gor[k]=(w,'?');yeni.append((*k,w))
    for t in yeni: gor.pop(t[:2],None)
    sira=list(dict.fromkeys(yeni))
def jar(i):
    (g,a),(v,t)=i;u=f"{g.replace('.','/')}/{a}/{v}/{a}-{v}"
    if t=='aar':
        import io,zipfile;b=al(u+'.aar');b=b and zipfile.ZipFile(io.BytesIO(b)).read('classes.jar')
    else: b=al(u+'.jar')
    if b: open(f'{D}/{a}-{v}.jar','wb').write(b)
    return a,v,len(b or b'')
with ThreadPoolExecutor(6) as x: S=list(x.map(jar,gor.items()))
print(len(S),'jar', sum(s[2] for s in S)//1024,'kB; eksik',[s for s in S if not s[2]])
