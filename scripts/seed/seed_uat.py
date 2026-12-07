"""Explicit, resumable authenticated-API UAT seed. No SQL mutations or silent retries."""
import argparse
import contextlib
import datetime as dt
import getpass
import hashlib
import http.cookiejar
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid

REPO = Path(__file__).resolve().parents[2]
DATASET = Path(__file__).with_name('dataset.json')
BASE = 'http://127.0.0.1:8080'

class Blocked(RuntimeError): pass
class ApiFailure(Blocked):
    def __init__(self, method, path, status, code='HTTP_ERROR'):
        self.status = status
        super().__init__(f'{method} {path}: HTTP {status}, {code}; inspect state before resume')

def check(value, message):
    if not value: raise Blocked(message)

def write_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix('.tmp')
    temporary.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    os.replace(temporary, path)

def digest(value):
    def sanitized(v):
        if isinstance(v, dict): return {k: ('<runtime-secret>' if k.lower() == 'password' else sanitized(x)) for k, x in v.items()}
        if isinstance(v, list): return [sanitized(x) for x in v]
        return v
    return hashlib.sha256(json.dumps(sanitized(value), sort_keys=True, ensure_ascii=False).encode()).hexdigest()

class Session:
    def __init__(self, base, username, password):
        self.base = base
        self.http = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.identity = self.request('POST', '/api/v1/auth/login', {'username': username, 'password': password})
        check(self.identity['username'] == username, 'Unexpected authenticated employee')
    def request(self, method, path, body=None, statuses=(200,), headers=None):
        headers = dict(headers or {})
        if method != 'GET':
            csrf = self.request('GET', '/api/v1/auth/csrf')
            headers[csrf['headerName']] = csrf['token']
        data = None if body is None else json.dumps(body, ensure_ascii=False).encode('utf-8')
        if data is not None: headers['Content-Type'] = 'application/json'
        try:
            response = self.http.open(urllib.request.Request(self.base + path, data=data, method=method, headers=headers), timeout=30)
        except urllib.error.HTTPError as error: response = error
        except (OSError, TimeoutError): raise Blocked(f'{method} {path}: connection outcome unknown; no automatic retry') from None
        with response:
            raw = response.read()
            try: result = json.loads(raw) if raw else {}
            except ValueError: result = {}
            if response.code not in statuses:
                code = result.get('code', 'HTTP_ERROR')
                if not isinstance(code, str) or not re.fullmatch('[A-Z_]+', code): code = 'HTTP_ERROR'
                raise ApiFailure(method, path, response.code, code)
            return result
    def pages(self, path):
        for page in range(100):
            sep = '&' if '?' in path else '?'
            result = self.request('GET', f'{path}{sep}page={page}&size=100')
            check(result.get('page') == page and result.get('size') == 100, 'Mismatched pagination response')
            yield from result['items']
            if page + 1 >= result['totalPages']: return
        raise Blocked('More than 10,000 matching records; narrow/review the seed namespace')

def target_proof():
    path = Path(os.environ['LOCALAPPDATA']) / 'CSM-Development/backend.json'
    try: proof = json.loads(path.read_text(encoding='utf-8-sig'))
    except (OSError, ValueError): raise Blocked('Development launcher attestation missing; use scripts/dev/start-backend.ps1') from None
    check(proof.get('url') == BASE and proof.get('databaseUrl') == 'jdbc:mysql://127.0.0.1:3306/computer_store_dev', 'Wrong backend target')
    check(Path(proof['repo']).resolve() == REPO, 'Backend belongs to another checkout')
    check(proof['launcherSha256'].lower() == hashlib.sha256((REPO/'scripts/dev/start-backend.ps1').read_bytes()).hexdigest(), 'Launcher changed; restart it')
    check(proof['jarSha256'].lower() == hashlib.sha256(Path(proof['jar']).read_bytes()).hexdigest(), 'Backend artifact changed')
    pid = int(proof['pid'])
    command = "$p=Get-CimInstance Win32_Process -Filter 'ProcessId="+str(pid)+"';$tcp=Get-NetTCPConnection -State Listen -LocalPort 8080 -ErrorAction SilentlyContinue;@{pid=$p.ProcessId;command=$p.CommandLine;owners=@($tcp.OwningProcess)}|ConvertTo-Json -Compress"
    result = subprocess.run(['powershell.exe', '-NoProfile', '-Command', command], capture_output=True, text=True, timeout=10)
    try: actual = json.loads(result.stdout)
    except ValueError: raise Blocked('Cannot verify backend process identity') from None
    check(actual['pid'] == pid and pid in actual['owners'] and proof['jar'] in actual['command']
          and '--spring.datasource.url=jdbc:mysql://127.0.0.1:3306/computer_store_dev' in actual['command']
          and '--spring.flyway.enabled=false' in actual['command'], 'Backend process/port/target mismatch')
    return proof

@contextlib.contextmanager
def state_lock(state):
    state.mkdir(parents=True, exist_ok=True)
    handle = (state/'seed.lock').open('a+b')
    try:
        handle.seek(0); handle.write(b'0'); handle.flush(); handle.seek(0)
        if os.name == 'nt':
            import msvcrt
            msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
        else:
            import fcntl
            fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
        yield
    except OSError: raise Blocked('Seed state is locked or unavailable; do not run parallel seeders') from None
    finally: handle.close()

class Engine:
    def __init__(self, dataset, prefix, state, sessions, new_passwords, resume=False, base=BASE):
        self.data, self.prefix, self.state, self.sessions, self.passwords = dataset, prefix, Path(state), sessions, new_passwords
        self.base = base
        self.file = self.state/'manifest.json'
        self.manifest = json.loads(self.file.read_text(encoding='utf-8')) if self.file.exists() else {
            'version': 1, 'prefix': prefix, 'dataset': digest(dataset), 'base': base, 'operations': {}, 'resources': {}}
        check(self.manifest['prefix'] == prefix and self.manifest['dataset'] == digest(dataset) and self.manifest['base'] == base, 'Manifest/dataset/target mismatch')
        check(resume or not self.manifest['operations'], 'State exists: use explicit --resume; never remove the manifest to retry')
        self.ids = self.manifest['resources']
        self.new_run = not self.manifest['operations']
    def save(self): write_json(self.file, self.manifest)
    def api(self, actor, method, path, body=None, statuses=(200,), headers=None):
        return self.sessions[actor].request(method, '/api/v1/'+path, body, statuses, headers)
    def all(self, actor, path): return list(self.sessions[actor].pages('/api/v1/'+path))
    def action(self, key, actor, path, body=None, statuses=(200,), reconcile=None, payment=False):
        operations = self.manifest['operations']
        fingerprint = digest([actor, path, body])
        old = operations.get(key)
        if old:
            check(old['fingerprint'] == fingerprint, 'Operation changed since previous attempt: '+key)
            if old['state'] == 'done': return old['result']
            if old['state'] == 'pending' and not payment:
                recovered = reconcile() if reconcile else None
                check(recovered is not None, 'Ambiguous pending operation '+key+'; no retry. Reconcile the committed API record with the manifest before continuing')
                result = {'id': recovered.get('id'), 'status': recovered.get('status')}
                old.update(state='done', result=result); self.save(); return result
        entry = old or {'fingerprint': fingerprint}
        operations[key] = entry
        entry['state'] = 'pending'
        if payment: entry.setdefault('paymentKey', str(uuid.uuid4()))
        self.save() # Intent and payment key reach disk before any HTTP write.
        try:
            result = self.api(actor, 'POST', path, body, statuses, {'Idempotency-Key': entry['paymentKey']} if payment else None)
        except ApiFailure as error:
            if 400 <= error.status < 500 and error.status != 409:
                entry['state'] = 'rejected'; entry['httpStatus'] = error.status; self.save()
            raise
        entry.update(state='done', result={'id': result.get('id'), 'status': result.get('status')})
        self.save()
        return entry['result']
    def create(self, key, actor, collection, body, identity=None):
        def reconcile():
            if not identity: return None
            field, value = identity
            matches = [row for row in self.all(actor, collection) if row.get(field) == value]
            check(len(matches) <= 1, 'Duplicate seed identifier')
            if matches:
                row = self.api(actor, 'GET', collection+'/'+matches[0]['id'])
                for name in ('code','username','name','fullName','stocktakeNo','adjustmentNo'):
                    if name in body: check(row.get(name) == body[name], 'Pending-create identity differs')
                return row
        result = self.action(key, actor, collection, body, (201,), reconcile)
        check(result['id'], 'Create did not return a string ID')
        self.ids[key] = result['id']; self.save(); return result['id']
    def transition(self, key, actor, path, after, status, body=None):
        def reconcile():
            record = self.api(actor, 'GET', after)
            return record if record.get('status') == status else None
        return self.action(key, actor, path, body, reconcile=reconcile)
    def item(self, key, actor, path, body):
        def reconcile():
            parent = self.api(actor, 'GET', path.rsplit('/items',1)[0])
            candidates = [r for r in parent['items'] if r.get('productId') == body.get('productId') or r.get('salesOrderItemId') == body.get('salesOrderItemId') and 'salesOrderItemId' in body]
            if len(candidates) != 1: return None
            return parent if all(candidates[0].get(k) == v for k,v in body.items()) else None
        return self.action(key, actor, path, body, reconcile=reconcile)
    def price(self, index): return int(self.data['products'][index]['price'])
    def lines(self, number):
        if number == 10: return [(38,11),(39,15)]
        return [((number-1)*2, 1+number%2),((number-1)*2+1,1+number%2)]
    def product(self, index): return self.ids[self.data['products'][index]['key']]
    def prerequisites(self):
        for actor in ('admin','manager'):
            self.api(actor, 'GET', 'auth/me')
        capabilities = self.api('manager','GET','auth/ui-capabilities')['permissions']
        check(all(p in capabilities for p in ('PRODUCT_CREATE','PRODUCT_PRICE_UPDATE','ADJUSTMENT_APPROVE','RETURN_CONFIRM','REPORT_REVENUE_READ','REPORT_SALES_READ','INVENTORY_READ')), 'Required UAT gates/capabilities unavailable')
        self.api('manager','GET','reports/overview')
        if self.new_run:
            for actor, path, field in [('admin','employees','username'),('manager','categories','code'),('manager','products','sku'),('manager','suppliers','code'),('manager','customers','code'),('manager','stocktakes','stocktakeNo'),('manager','adjustments','adjustmentNo')]:
                check(not any(str(r.get(field,'')).upper().startswith(self.prefix+('.' if field=='username' else '-')) for r in self.all(actor,path)), 'Prefix already exists without this manifest: '+path)
            today = dt.datetime.now(dt.timezone(dt.timedelta(hours=7))).date()
            self.manifest['fromDate'] = today.isoformat(); self.manifest['toDate'] = (today+dt.timedelta(days=7)).isoformat()
            self.manifest['reportBaseline'] = self.revenue()['summary']; self.save()
        check(dt.datetime.now(dt.timezone(dt.timedelta(hours=7))).date().isoformat() <= self.manifest['toDate'], 'Resume window expired; do not backdate. Review P07/report evidence')
    def revenue(self):
        return self.api('manager','GET',f"reports/revenue?fromDate={self.manifest['fromDate']}&toDate={self.manifest['toDate']}")
    def seed(self):
        self.prerequisites()
        for row in self.data['employees']:
            username=self.prefix.lower()+'.'+row['key']
            self.create('employee-'+row['key'],'admin','employees',{'username':username,'fullName':row['fullName'],'email':self.prefix.lower()+'.'+row['email'],'phone':row['phone'],'password':self.passwords[row['key']],'roles':[row['role']]},('username',username))
            self.sessions[row['key']]=Session(self.base,username,self.passwords[row['key']])
            me=self.api(row['key'],'GET','auth/me');check(me['userId']==self.ids['employee-'+row['key']], 'Created account identity differs')
            staff=self.api('admin','GET','employees/'+self.ids['employee-'+row['key']]);check(staff['roles']==[row['role']], 'Created account role differs')
        for key,actor,path,rows in [('category','manager','categories',self.data['categories']),('supplier','manager','suppliers',self.data['suppliers']),('customer','sales01','customers',self.data['customers'])]:
            for row in rows:
                body={k:v for k,v in row.items() if k!='key'}
                body['code']=self.prefix+'-'+row['key']
                if key=='category': body['name']=row['name']
                self.create(row['key'],actor,path,body,('code',body['code']))
        for row in self.data['products']:
            info={'sku':self.prefix+'-'+row['key'],'name':row['name'],'categoryId':self.ids[row['category']],'minStockLevel':row['minStockLevel']}
            self.create(row['key'],'manager','products',{'information':info,'sellingPrice':row['price']},('sku',info['sku']))
        for number in range(1,9):
            key=f'purchase-{number:02}'
            pid=self.create(key,'warehouse01','purchases',{'supplierId':self.ids[self.data['suppliers'][(number-1)%6]['key']],'notes':self.prefix+f' PURCHASE {number:02}'})
            path='purchases/'+pid
            pairs=[(i,int(self.data['products'][i]['openingPurchaseQuantity'])) for i in range((number-1)*8,number*8)] if number<=5 else ([(0,3),(39,1)] if number==8 else [(number-6,2)])
            for index,quantity in pairs:
                self.item(key+f'-line-{index}','warehouse01',path+'/items',{'productId':self.product(index),'quantity':str(quantity),'unitCost':self.data['products'][index]['unitCost']})
            if number<=5 or number==8: self.transition(key+'-confirm','warehouse01',path+'/confirm',path,'CONFIRMED')
            elif number==7: self.transition(key+'-cancel','warehouse01',path+'/cancel',path,'CANCELLED',{'reason':'Hủy phiếu nhập mẫu UAT, chưa nhập kho'})
        for number in range(1,21):
            actor='sales01' if number%2 else 'sales02'
            key=f'sale-{number:02}'
            sid=self.create(key,actor,'sales-orders',{'customerId':self.ids[self.data['customers'][(number-1)%20]['key']],'notes':self.prefix+f' SALE {number:02}'})
            path='sales-orders/'+sid
            for index,quantity in self.lines(number): self.item(key+f'-line-{index}',actor,path+'/items',{'productId':self.product(index),'quantity':str(quantity)})
            total=sum(self.price(i)*q for i,q in self.lines(number))
            if number<=16:
                self.transition(key+'-confirm',actor,path+'/confirm',path,'CONFIRMED')
                if number<=12 or number==15:
                    amount=total//2 if number in (10,11,12,15) else total
                    if number==1:
                        first=total//3
                        self.action(key+'-pay-1',actor,path+'/payments',{'amount':str(first),'method':'CASH'},(200,201),payment=True)
                        # Exercise retry with the same actor/key/payload; it must not create a second payment.
                        op=self.manifest['operations'][key+'-pay-1']
                        replay=self.api(actor,'POST',path+'/payments',{'amount':str(first),'method':'CASH'},(200,),{'Idempotency-Key':op['paymentKey']})
                        check(replay['replayed'] is True,'Payment replay contract failed')
                        self.action(key+'-pay-2',actor,path+'/payments',{'amount':str(total-first),'method':'BANK_TRANSFER'},(200,201),payment=True)
                    else: self.action(key+'-pay',actor,path+'/payments',{'amount':str(amount),'method':'CASH' if number%2 else 'CARD'},(200,201),payment=True)
                if number<=10: self.transition(key+'-complete',actor,path+'/complete',path,'COMPLETED')
                if number in (15,16): self.transition(key+'-cancel',actor,path+'/cancel',path,'CANCELLED',{'reason':'Hủy đơn mẫu UAT, hoàn tiền và đảo kho theo nghiệp vụ'})
            elif number==17: self.transition(key+'-cancel',actor,path+'/cancel',path,'CANCELLED',{'reason':'Hủy đơn nháp mẫu UAT'})
        for number in range(1,4):
            actor='sales01' if number%2 else 'sales02';order='sales-orders/'+self.ids[f'sale-{number:02}']
            rid=self.create(f'return-{number}',actor,order+'/returns',{'reason':self.prefix+f' RETURN {number}: hàng trả mẫu giả lập'})
            line=self.api(actor,'GET',order)['items'][0]
            self.item(f'return-{number}-line',actor,order+'/returns/'+rid+'/items',{'salesOrderItemId':line['id'],'quantity':'1','restockQuantity':'0' if number==2 else '1'})
            if number<=2:self.transition(f'return-{number}-confirm','manager',order+'/returns/'+rid+'/confirm',order+'/returns/'+rid,'CONFIRMED')
        for number,indices in [(1,[34,35]),(2,[36]),(3,[37])]:
            key=f'stocktake-{number}'
            tid=self.create(key,'warehouse01','stocktakes',{'stocktakeNo':self.prefix+f'-ST{number:02}','productIds':[self.product(i) for i in indices]},('stocktakeNo',self.prefix+f'-ST{number:02}'))
            path='stocktakes/'+tid
            for index in indices:
                record=self.api('warehouse01','GET',path);line=next(x for x in record['items'] if x['productId']==self.product(index))
                counted=int(line['systemQuantity'])+(1 if number==1 and index==34 else -1 if number==3 else 0)
                body={'countedQuantity':str(counted)}
                def reconcile(p=path,i=index,v=str(counted)):
                    r=self.api('warehouse01','GET',p)
                    return r if next(x for x in r['items'] if x['productId']==self.product(i))['countedQuantity']==v else None
                self.action(key+f'-count-{index}','warehouse01',path+'/items/'+self.product(index)+'/count',body,reconcile=reconcile)
            if number in (1,3):
                adj=1 if number==1 else 2
                aid=self.create(f'adjustment-{adj}','warehouse01','adjustments/from-stocktakes/'+tid,{'adjustmentNo':self.prefix+f'-AD{adj:02}','reason':'Chênh lệch kiểm kê mẫu UAT'})
                if number==1:self.transition('adjustment-1-approve','manager','adjustments/'+aid+'/approve','adjustments/'+aid,'APPROVED')
        report=self.verify()
        write_json(self.state/'report.json',report)
        self.manifest['complete']=True;self.save()
        print(json.dumps(report,ensure_ascii=False,indent=2))
        return report
    def verify(self):
        expected=[int(p['openingPurchaseQuantity']) for p in self.data['products']];expected[0]+=3;expected[39]+=1
        counts=[1]*40;counts[0]+=1;counts[39]+=1
        sources={'PURCHASE_ITEM':set(),'SALES_ORDER_ITEM':set(),'SALES_RETURN_ITEM':set(),'INVENTORY_ADJUSTMENT_ITEM':set()}
        for number in range(1,9):
            record=self.api('manager','GET','purchases/'+self.ids[f'purchase-{number:02}'])
            check(record['notes']==self.prefix+f' PURCHASE {number:02}', 'Purchase namespace mismatch')
            check(record['status']==('CONFIRMED' if number<=5 or number==8 else 'CANCELLED' if number==7 else 'DRAFT'),'Purchase lifecycle mismatch')
            if record['status']=='CONFIRMED':sources['PURCHASE_ITEM'].update(x['id'] for x in record['items'])
        for number in range(1,4):
            record=self.api('manager','GET','sales-orders/'+self.ids[f'sale-{number:02}']+'/returns/'+self.ids[f'return-{number}'])
            check(record['status']==('CONFIRMED' if number<=2 else 'DRAFT') and len(record['items'])==1,'Return lifecycle mismatch')
            check(record['items'][0]['quantity']=='1' and record['items'][0]['restockQuantity']==('0' if number==2 else '1'),'Return/restock quantity mismatch')
            if number<=2:sources['SALES_RETURN_ITEM'].update(x['id'] for x in record['items'])
        sources['INVENTORY_ADJUSTMENT_ITEM'].update(x['id'] for x in self.api('manager','GET','adjustments/'+self.ids['adjustment-1'])['items'])
        gross=sold=payment_count=0
        for number in range(1,21):
            r=self.api('manager','GET','sales-orders/'+self.ids[f'sale-{number:02}'])
            status='COMPLETED' if number<=10 else 'CONFIRMED' if number<=14 else 'CANCELLED' if number<=17 else 'DRAFT'
            check(r['status']==status,'Sales lifecycle mismatch')
            total=sum(self.price(i)*q for i,q in self.lines(number))
            if number<=16:
                sources['SALES_ORDER_ITEM'].update(x['id'] for x in r['items'])
                for index,q in self.lines(number):expected[index]-=q;counts[index]+=1
            if number in (15,16):
                for index,q in self.lines(number):expected[index]+=q;counts[index]+=1
            if number<=10:gross+=total;sold+=sum(q for _,q in self.lines(number))
            if number<=17:
                pay=self.api('manager','GET','sales-orders/'+r['id']+'/payments')
                payment_count+=pay['totalElements']
                paid=total if number<=9 else total//2 if number in (10,11,12) else 0
                if number==1:paid-=self.price(0)
                if number==2:paid-=self.price(2)
                check(pay['paidAmount']==str(paid),'Payment/refund net mismatch')
                outstanding=None if number>=15 else str(total-total//2) if number in (10,11,12) else str(total) if number in (13,14) else '0'
                check(pay['outstandingAmount']==outstanding,'Outstanding amount mismatch')
        expected[0]+=1;counts[0]+=1;expected[34]+=1;counts[34]+=1
        check(payment_count==14,'Payment record count / idempotency mismatch')
        actual=[];ledger_count=0;all_movements=[]
        for index,quantity in enumerate(expected):
            stock=self.api('manager','GET','reports/inventory/products/'+self.product(index))
            check(stock['quantityOnHand']==str(quantity),'Balance mismatch for '+self.data['products'][index]['key']);actual.append(stock['quantityOnHand'])
            movements=self.all('warehouse01','inventory/movements?productId='+self.product(index))
            check(len(movements)==counts[index] and sum(int(x['quantityDelta']) for x in movements)==quantity,'Ledger count/signed quantity mismatch')
            check(all(m['productId']==self.product(index) for m in movements),'Movement product filter mismatch')
            check(int(max(movements,key=lambda m:int(m['id']))['quantityAfter'])==quantity,'Ledger read-back tail differs from balance')
            all_movements.extend(movements)
            check(len({m['id'] for m in movements})==len(movements) and all(m['sourceId'] and m['sourceType'] for m in movements),'Missing/duplicate movement provenance')
            ledger_count+=len(movements)
        known={m['id']:m for m in all_movements}
        for move in all_movements:
            if move['sourceType']=='REVERSAL':
                check(move['sourceId'] in known and known[move['sourceId']]['transactionType']=='SALE_OUT','Reversal provenance mismatch')
            else:check(move['sourceId'] in sources.get(move['sourceType'],set()),'Ledger source belongs to another document')
        check(ledger_count==80,'Expected exactly 80 seed ledger rows')
        seed_ids={self.prefix+'-'+p['key'] for p in self.data['products']}
        for kind,predicate in [('ALL',lambda q:True),('LOW',lambda q:q<=3),('OUT',lambda q:q==0)]:
            selected={row['sku'] for row in self.all('manager','reports/inventory?filter='+kind) if row['sku'] in seed_ids}
            check(selected=={self.prefix+'-'+self.data['products'][i]['key'] for i,q in enumerate(expected) if predicate(q)},'Inventory report filter mismatch: '+kind)
        for n,status in [(1,'COMPLETED'),(2,'COMPLETED'),(3,'PENDING_APPROVAL')]:check(self.api('manager','GET','stocktakes/'+self.ids[f'stocktake-{n}'])['status']==status,'Stocktake status mismatch')
        for n,status in [(1,'APPROVED'),(2,'PENDING')]:check(self.api('manager','GET','adjustments/'+self.ids[f'adjustment-{n}'])['status']==status,'Adjustment status mismatch')
        expected_report={'grossRevenue':gross,'returnValue':self.price(0)+self.price(2),'netRevenue':gross-self.price(0)-self.price(2),'quantitySold':sold,'quantityReturned':2,'netQuantity':sold-2}
        summary=self.revenue()['summary'];baseline=self.manifest['reportBaseline']
        for field,value in expected_report.items():check(int(summary[field])-int(baseline[field])==value,'Revenue reconciliation mismatch / concurrent unrelated writers: '+field)
        observed={}
        for actor,path,field,key in [('manager','categories','code','categories'),('manager','products','sku','products'),('manager','suppliers','code','suppliers'),('manager','customers','code','customers'),('admin','employees','username','newEmployees'),('manager','stocktakes','stocktakeNo','stocktakes'),('manager','adjustments','adjustmentNo','adjustments')]:observed[key]=sum(str(x.get(field,'')).upper().startswith(self.prefix+('.' if field=='username' else '-')) for x in self.all(actor,path))
        for key,value in {'categories':8,'products':40,'suppliers':6,'customers':20,'newEmployees':4,'stocktakes':3,'adjustments':2}.items():check(observed[key]==value,'Dataset count mismatch: '+key)
        return {'status':'API_PASS','prefix':self.prefix,'sampleCounts':dict(observed,purchases=8,salesOrders=20,returns=3,employeesIncludingExistingAdminManager=6),'balances':{'expected':[str(x) for x in expected],'actual':actual},'ledgerRows':ledger_count,'paymentRows':payment_count,'expectedRevenueDelta':{k:str(v) for k,v in expected_report.items()},'actualRevenueDelta':{k:str(int(summary[k])-int(baseline[k])) for k in expected_report},'lowStockProduct':self.data['products'][38]['key'],'outOfStockProduct':self.data['products'][39]['key'],'note':'API evidence; final SQL protected-row verification is separate. Old data is never reset or removed.'}

def backup_proof(state,prefix):
    try:proof=json.loads((state/'backup-proof.json').read_text(encoding='utf-8'))
    except (OSError,ValueError):raise Blocked('Run seed-uat.ps1 for mandatory verified post-V21 backup') from None
    check(proof['target']=='jdbc:mysql://127.0.0.1:3306/computer_store_dev' and proof['prefix']==prefix and proof['history']==21,'Backup proof target/prefix/history mismatch')
    check(proof['datasetSha256']==hashlib.sha256(DATASET.read_bytes()).hexdigest(),'Backup dataset changed')
    dump=Path(proof['dump']).resolve()
    check(not dump.is_relative_to(REPO),'Backup must be outside Git')
    check(proof['sha256']==hashlib.sha256(dump.read_bytes()).hexdigest(),'Backup file changed; do not seed')

def load_dataset():
    d=json.loads(DATASET.read_text(encoding='utf-8'))
    check([len(d[k]) for k in ('employees','categories','products','suppliers','customers')]==[4,8,40,6,20],'Dataset shape invalid')
    check(all(p['price'].isdigit() and int(p['price'])>0 for p in d['products']),'Invalid decimal-string price')
    check(all(row['email'].endswith('.invalid') and row['phone'].startswith('000') for row in d['suppliers']+d['customers']),'Contacts must be fake/reserved')
    return d

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--prefix',default='UATV1');parser.add_argument('--apply',action='store_true');parser.add_argument('--resume',action='store_true');parser.add_argument('--check-target',action='store_true')
    args=parser.parse_args();check(re.fullmatch('[A-Z][A-Z0-9]{1,9}',args.prefix),'Invalid prefix')
    data=load_dataset()
    if args.check_target:target_proof();print('PASS: launcher, backend PID, port and exact development datasource');return
    if not args.apply:print(json.dumps({'mode':'OFFLINE_DRY_RUN','noHTTPorDatabaseWrites':True,'expectedSampleCounts':data['expected'],'newEmployees':4,'preservedExistingActors':2,'states':'Purchase draft/confirmed/cancelled; Sales draft/confirmed/completed/cancelled; partial/full/zero payment; two confirmed returns plus one draft; one pending adjustment keeps its SKU restricted'},ensure_ascii=False,indent=2));return
    target_proof();state=Path(os.environ['LOCALAPPDATA'])/'CSM-UAT'/args.prefix
    backup_proof(state,args.prefix)
    if (state/'manifest.json').exists() and not args.resume: raise Blocked('State exists: use --resume; never delete the manifest to retry')
    sessions={};passwords={}
    try:
        with state_lock(state):
            for actor,default in [('admin','admin.csm'),('manager','manager.csm')]:
                username=input(f'Existing {actor} username [{default}]: ').strip() or default
                sessions[actor]=Session(BASE,username,getpass.getpass(f'{actor} employee password: '))
            for row in data['employees']:
                passwords[row['key']]=getpass.getpass(f"Password for new/resumed {args.prefix.lower()}.{row['key']}: ")
                check(8<=len(passwords[row['key']]) and len(passwords[row['key']].encode('utf-8'))<=72,'New account password must satisfy 8 characters / 72 UTF-8 bytes')
            Engine(data,args.prefix,state,sessions,passwords,args.resume).seed()
    finally:passwords.clear();sessions.clear()

if __name__=='__main__':
    try:main()
    except (Blocked,OSError,ValueError,KeyError) as error:
        # Never print raw HTTP bodies, headers, cookies, command environments or credentials.
        message=str(error) if isinstance(error,Blocked) else type(error).__name__
        print('BLOCKED: '+message,file=sys.stderr);sys.exit(1)
