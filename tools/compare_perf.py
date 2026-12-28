from pathlib import Path
import json
p=Path('smoke-results');a=json.loads((p/'baseline'/'performance.json').read_text());b=json.loads((p/'compact'/'performance.json').read_text());out={}
for state in ('expanded','minimized'):
 x,y=a[state],b[state]
 assert y['median_pixels']<x['median_pixels']*.45,(state,x,y)
 def metric(key):
  u,v=x[key],y[key]
  return {'baseline':u,'compact':v,'reduction_percent': round((1-v/u)*100,2) if u else None}
 out[state]={k:metric(k) for k in ('median_pixels','median_app_pss_kb','median_renderer_pss_kb','median_app_cpu_percent','median_renderer_cpu_percent')}
assert (p/'baseline'/'result.txt').exists() and (p/'compact'/'result.txt').exists()
(p/'comparison.json').write_text(json.dumps(out,indent=2))
print('COMPARISON',json.dumps(out,indent=2))
