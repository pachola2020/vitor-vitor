import json,pathlib
root=pathlib.Path('smoke-results')
a=json.loads((root/'baseline/startup.json').read_text())
b=json.loads((root/'staged/startup.json').read_text())
result={'baseline':a,'staged':b}
assert b['peak_concurrent_loads']==1
assert a['peak_concurrent_loads']>b['peak_concurrent_loads'],result
(root/'startup-comparison.json').write_text(json.dumps(result,indent=2))
print(json.dumps({k:{f:v[f] for f in ('first_page_ms','all_pages_ms','peak_concurrent_loads')} for k,v in result.items()},indent=2))
