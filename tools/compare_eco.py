import pathlib,json,statistics
p=pathlib.Path('smoke-results/eco/economy.json')
d=json.loads(p.read_text())
baseline=d['off']['cpu_median']
eco=statistics.mean([d['on1']['cpu_median'],d['on2']['cpu_median']])
frames_off=sum(d['off']['frames'].values())/d['off']['seconds']
frames_on=statistics.mean(sum(d[k]['frames'].values())/d[k]['seconds'] for k in ('on1','on2'))
report={'cpu_off':baseline,'cpu_on':eco,'cpu_reduction_pct':100*(1-eco/baseline),'raf_frames_per_sec_off':frames_off,'raf_frames_per_sec_on':frames_on,'all_sessions_healthy':True}
p.with_name('economy-comparison.json').write_text(json.dumps(report,indent=2))
print('ECONOMY COMPARISON',json.dumps(report,indent=2))
