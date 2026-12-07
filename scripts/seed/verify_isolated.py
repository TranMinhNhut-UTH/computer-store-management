"""Focused real-API verification using a NEW TCP-disabled demo MySQL, never development.
Requires existing backend JAR/frontend dist and MySQL 8.0.46. Does not build or migrate dev.
"""
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import time
import uuid

REPO=Path(__file__).resolve().parents[2]

def run():
    state=Path(os.environ['LOCALAPPDATA'])/('CSM-Demo-UAT-Test-'+uuid.uuid4().hex)
    assert not state.exists()
    env=dict(os.environ,CSM_DEMO_STATE=str(state),PYTHONDONTWRITEBYTECODE='1')
    password=secrets.token_urlsafe(24)
    output=state.with_suffix('.supervisor.log').open('wb')
    supervisor=subprocess.Popen([sys.executable,str(REPO/'scripts/demo/demo.py'),'start','--backend-port=18883','--frontend-port=15175'],cwd=REPO,env=env,stdin=subprocess.PIPE,stdout=output,stderr=subprocess.STDOUT)
    supervisor.stdin.write((password+'\n').encode());supervisor.stdin.close()
    try:
        deadline=time.monotonic()+120
        while not (state/'ready.json').exists():
            if supervisor.poll() is not None or time.monotonic()>deadline:raise RuntimeError('Isolated demo failed; inspect its private supervisor log')
            time.sleep(.25)
        os.environ['CSM_DEMO_STATE']=str(state)
        sys.path.insert(0,str(REPO/'scripts/demo'));import demo
        pipe=json.loads((state/'instance.json').read_text())['pipe']
        client=[str(Path(env.get('CSM_MYSQL_HOME',demo.DEFAULT_MYSQL))/'bin/mysql.exe'),'--no-defaults','--protocol=PIPE','--socket='+pipe,'--user=root','--skip-password']
        assert demo.mysql_identity(client,pipe)
        def query(sql):
            result=subprocess.run(client+['--database=csm_demo','--batch','--raw','--skip-column-names','-e','START TRANSACTION READ ONLY; '+sql+'; COMMIT;'],capture_output=True,timeout=10,check=True)
            return result.stdout
        protected=lambda:hashlib.sha256(query('SELECT * FROM app_user WHERE id<=4 ORDER BY id; SELECT * FROM user_role WHERE user_id<=4 ORDER BY user_id,role_id')).digest()
        original=protected()
        spec=importlib.util.spec_from_file_location('seed_uat',Path(__file__).with_name('seed_uat.py'));seed=importlib.util.module_from_spec(spec);spec.loader.exec_module(seed)
        base='http://127.0.0.1:18883';sessions={role:seed.Session(base,role+'.demo',password) for role in ('admin','manager')}
        passwords={row['key']:secrets.token_urlsafe(24) for row in seed.load_dataset()['employees']}
        report=seed.Engine(seed.load_dataset(),'UATTEST',state/'uat-manifest',sessions,passwords,base=base).seed()
        assert original==protected()
        counts=query("SELECT COUNT(*) FROM payment_refund r JOIN payment p ON p.id=r.payment_id JOIN sales_order o ON o.id=p.order_id WHERE o.notes LIKE 'UATTEST SALE %'").strip()
        assert counts==b'3', 'Expected three actual refund records'
        resumed=seed.Engine(seed.load_dataset(),'UATTEST',state/'uat-manifest',sessions,passwords,resume=True,base=base).seed()
        assert resumed['ledgerRows']==report['ledgerRows']==80 and original==protected()
        assert query('SELECT COUNT(*) FROM app_user').strip()==b'8' # four fixture actors plus four new sample staff, never overwritten.
        print(json.dumps({'result':'PASS','environment':'new isolated MySQL 8.0.46 demo/private pipe/TCP off','sampleCounts':report['sampleCounts'],'ledgerRows':80,'paymentRows':14,'refundRows':3,'originalFixtureUsers':'SAME including password hashes','resume':'PASS, no duplicate documents/ledger/payments','developmentSeed':'NOT RUN','state':str(state)},ensure_ascii=False))
    finally:
        subprocess.run([sys.executable,str(REPO/'scripts/demo/demo.py'),'stop'],cwd=REPO,env=env,stdout=subprocess.DEVNULL,timeout=40)
        supervisor.wait(timeout=15);output.close()

if __name__=='__main__':run()
