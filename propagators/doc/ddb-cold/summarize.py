import csv
from collections import defaultdict
from statistics import median, mean
from pathlib import Path

arms = ['stock','random','individual','conditional','direction']
seeds = [i for i in range(12) if i % 4]
data = defaultdict(dict)
for j in range(3):
    for line in Path(f'job{j}.edn').read_text().splitlines():
        if line.startswith('[:waiting'):
            continue
        case, stage, scope, mode, seed, alloc, cpu, worlds, back, skip, calls, informed, same, trace = line[1:-1].split()
        if int(seed) in seeds:
            key = (case,stage,scope,mode[1:])
            assert int(seed) not in data[key]
            data[key][int(seed)] = [int(cpu)/1e6,int(alloc)/1e6,int(worlds),int(back),int(skip),int(informed)>0,same=='false',trace]
assert len(data)==480 and all(set(x)==set(seeds) for x in data.values())
cases = list(dict.fromkeys(k[:2] for k in data))
cases.reverse()  # First scored round visited fixtures in reverse.
groups = {'overall':cases,'numeric':cases[:8],'extra':cases[8:22],'live':cases[22:]}
assert cases[22][0]=='arithmetic'
with open('comparison.csv','w') as stream:
    writer = csv.writer(stream,lineterminator='\n')
    writer.writerow(['scope','case','stage','method','mean_cpu_ms','mean_MB','mean_worlds','recoveries','pruned','trials_with_ranking_opportunity','trials_reordered_answers','median_cpu_ms','median_MB'])
    for scope in ['false','true']:
        label='all' if scope=='true' else 'first'
        for name,group in list(groups.items())+[(x,[x]) for x in cases]:
            for mode in arms:
                rows = [data[c,s,scope,mode] for c,s in group]
                trials = [[sum(r[i][k] for r in rows) for k in range(7)] for i in seeds]
                av = [round(mean(v),3) for v in zip(*trials)]
                row = [label,*(name if isinstance(name,tuple) else [name,'-']),mode,*av[:5],*[sum(v) for v in list(zip(*trials))[5:]],*[round(median(v),3) for v in list(zip(*trials))[:2]]]
                writer.writerow(row)
                if name in ['overall','numeric']: print(*row)
        for a,b in [('individual','random'),('conditional','random'),('direction','stock')]:
            diffs = [(c,s,sum(data[c,s,scope,a][i][2]-data[c,s,scope,b][i][2] for i in seeds)) for c,s in cases]
            print(label,a,'world deltas summed', [x for x in diffs if x[-1]])
amb = defaultdict(list)
for line in Path('amb.edn').read_text().splitlines():
    case,i,alloc,cpu,*_ = line.split()
    if int(i) in seeds: amb[case].append([int(cpu)/1e6,int(alloc)/1e6])
assert len(amb)==8 and all(len(v)==9 for v in amb.values())
print('AMB',*[sum(mean(x[k] for x in rows) for rows in amb.values()) for k in range(2)])
with open('comparison.csv','a') as stream:
    writer = csv.writer(stream,lineterminator='\n')
    for key, rows in amb.items():
        name = {'pythagorean':'triples','unsatisfiable':'unsat'}.get(key[2:],key[2:])
        writer.writerow(['all',name,'start','amb',*[round(mean(v),3) for v in zip(*rows)],*['']*5,*[round(median(v),3) for v in zip(*rows)]])
for scope in ['false','true']:
    for a,b in [('individual','random'),('conditional','random'),('direction','stock')]:
        d=[data[c,s,scope,a][i][2]-data[c,s,scope,b][i][2] for c,s in cases for i in seeds]
        print(scope,a,'vs',b,'fewer/equal/more',sum(x<0 for x in d),sum(x==0 for x in d),sum(x>0 for x in d))
