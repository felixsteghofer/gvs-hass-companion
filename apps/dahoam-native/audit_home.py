#!/usr/bin/env python3
"""Audit native Zuhause routing against retained source cards; private output only, no network."""
import argparse
import json
import os
from pathlib import Path
import subprocess
from collections import Counter

ROOT = Path(__file__).resolve().parents[2]
JDK = Path(os.environ.get('NEXTFLOOR_JDK', '/opt/homebrew/opt/openjdk@21'))


def private(value):
    path=Path(value).resolve()
    if not path.is_relative_to(ROOT/'.local'):raise argparse.ArgumentTypeError('Audit files must remain under ignored .local/')
    return path


def source(path):
    data=json.loads(path.read_text())
    if 'structuredContent' in data:data=data['structuredContent']
    elif 'content' in data:data=json.loads(data['content'][0]['text'])
    if 'config' in data:return data['config'],data.get('url_path','')
    if 'dashboard' in data:return data['dashboard'],data.get('dashboard_path','')
    return data,''


def escaped(value):return str(value).replace('|','\\|').replace('\n',' ').replace('\r',' ')


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--config',type=private,required=True)
    p.add_argument('--displays',type=private,required=True)
    p.add_argument('--dashboard',type=private)
    p.add_argument('--linked-power',type=private)
    p.add_argument('--out',type=private,required=True)
    a=p.parse_args();a.out.mkdir(parents=True,exist_ok=True)
    inputs=[]
    for label,path in [('primary',a.dashboard),('power',a.linked_power)]:
        if path:
            raw,url=source(path)
            if not url:raise SystemExit('Source export must include its dashboard path.')
            bundle=a.out/(label+'-source.json');bundle.write_text(json.dumps({'path':url,'dashboard':raw,'addon':label=='power'}));inputs.append(bundle)
    tools=ROOT/'.local/rea-gvs-s7/toolchain'
    cp=os.pathsep.join(map(str,[ROOT/'.local/dahoam/build/classes',tools/'json.jar']))
    classes=a.out/'audit-classes';classes.mkdir(exist_ok=True)
    subprocess.run([str(JDK/'bin/javac'),'--release','8','-encoding','UTF-8','-cp',cp,'-d',str(classes),str(ROOT/'apps/dahoam-native/tools/HomeAudit.java')],check=True,capture_output=True)
    result=a.out/'home-card-audit.json'
    subprocess.run([str(JDK/'bin/java'),'-cp',os.pathsep.join([str(classes),cp]),'org.example.dahoam.HomeAudit',str(a.config),str(a.displays),str(result),*map(str,inputs)],check=True)
    plan=json.loads(result.read_text());(a.out/'displays-for-zuhause.json').write_text(json.dumps(plan['displays'],ensure_ascii=False,indent=2))
    rows=plan['audit'];counts=Counter(r['status'] for r in rows);destinations=Counter(c['home_destination'] for c in plan['active_cards'])
    def table(items):
        lines=['| Source card | View | Type | Name / entity | Reason | Native destination |','| --- | --- | --- | --- | --- | --- |']
        for row in items:
            name=row.get('name') or row.get('title') or row.get('entity_id') or ('Navigate: '+row['navigation'] if row.get('navigation') else '(layout / unnamed)')
            if row.get('attribute'):name+=' · '+row['attribute']
            lines.append('| '+' | '.join(escaped(row.get(key,'')) for key in ['source_id','view','type'])+' | '+escaped(name)+' | '+escaped(row.get('reason',''))+' | '+escaped(row.get('destination',''))+' |')
        return lines
    retired=[r for r in rows if r['status'] in ('replaced','duplicate','unused')]
    missing=[r for r in rows if r['status']=='unused']
    lines=['# Zuhause card migration audit','',
           'Private owner-specific report. No HA dashboard, credentials, device assignment or actuator was changed by this audit.','',
           'Scope: every source card/container/badge in the retained dashboard exports supplied to this run, plus active blueprint records that have no matching original source. Views themselves and nested feature definitions are not counted as cards. Generated registry devices remain available through canonical native cards.','',
           '“Not rendered separately” includes native replacements and duplicates; it does not mean the underlying device/function was removed. Hidden/disabled records are reported separately. All original definitions remain in the retained blueprint.','',
           f'Source records: **{len(rows)}**. Retained source cards: **{counts["used"]}**; replaced: **{counts["replaced"]}**; duplicates: **{counts["duplicate"]}**; currently hidden/disabled: **{counts["hidden"]}**; no exposed native card: **{counts["unused"]}**.','',
           '## Content with no exposed native card','']
    lines+=table(missing) if missing else ['None in this audited scope.']
    lines+=['','## All cards no longer rendered separately','']+table(retired)
    lines+=['','## Hidden/disabled under current configuration','']+table([r for r in rows if r['status']=='hidden'])
    lines+=['','## Retained source cards and new native destinations','']+table([r for r in rows if r['status']=='used'])
    lines+=['','## Destination counts','']+[f'- `{escaped(key)}`: {value}' for key,value in sorted(destinations.items())]
    (a.out/'unused-cards.md').write_text('\n'.join(lines)+'\n')
    summary={'source_records':len(rows),'status_counts':dict(counts),'retired_families':dict(Counter(r['type'] for r in retired)),'active_native_cards':len(plan['active_cards']),'unexposed':len(missing)}
    (a.out/'summary.json').write_text(json.dumps(summary,indent=2))
    print(json.dumps(summary))


if __name__=='__main__':main()
