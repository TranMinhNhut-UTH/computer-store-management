import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

spec=importlib.util.spec_from_file_location('seed_uat',Path(__file__).with_name('seed_uat.py'))
seed=importlib.util.module_from_spec(spec);spec.loader.exec_module(seed)

class FakeSession:
    def __init__(self,result=None,error=None):self.calls=[];self.result=result or {'id':'17','status':'DRAFT'};self.error=error
    def request(self,*args):
        self.calls.append(args)
        if self.error:raise self.error
        return self.result

class SeedTests(unittest.TestCase):
    def engine(self,directory,session=None,resume=False):
        return seed.Engine(seed.load_dataset(),'UATV1',Path(directory),{'actor':session or FakeSession()}, {},resume)
    def test_dataset_is_exact_and_contacts_are_reserved(self):
        d=seed.load_dataset();self.assertEqual(d['expected']['products'],40)
        self.assertEqual({x['role'] for x in d['employees']},{'SALES_STAFF','WAREHOUSE_STAFF'})
        self.assertEqual(len({p['key'] for p in d['products']}),40)
        self.assertEqual(len(d['categories']),8)
        self.assertEqual(d['categories'][0]['name'],'Bộ vi xử lý')
        self.assertNotIn('?',json.dumps(d,ensure_ascii=False))
        self.assertTrue(all(x['email'].endswith('.invalid') for x in d['customers']+d['suppliers']))
    def test_intent_persisted_before_mutation_without_password_or_password_digest(self):
        with tempfile.TemporaryDirectory() as directory:
            class Session(FakeSession):
                def request(inner,*args):
                    manifest=json.loads((Path(directory)/'manifest.json').read_text())
                    self.assertEqual(manifest['operations']['create']['state'],'pending')
                    self.assertNotIn('not-a-real-password',json.dumps(manifest))
                    return {'id':'17'}
            e=self.engine(directory,Session());e.action('create','actor','employees',{'password':'not-a-real-password'},(201,))
            self.assertEqual(seed.digest({'password':'one'}),seed.digest({'password':'another'}))
    def test_successful_resume_does_not_write_again(self):
        with tempfile.TemporaryDirectory() as directory:
            first=self.engine(directory);first.action('new','actor','categories',{'code':'UATV1-C01'})
            session=FakeSession();e=self.engine(directory,session,True)
            self.assertEqual(e.action('new','actor','categories',{'code':'UATV1-C01'})['id'],'17');self.assertEqual(session.calls,[])
    def test_ambiguous_create_is_never_blindly_retried(self):
        with tempfile.TemporaryDirectory() as directory:
            session=FakeSession(error=seed.Blocked('unknown outcome'));e=self.engine(directory,session)
            with self.assertRaises(seed.Blocked):e.action('new','actor','purchases',{'notes':'UATV1 PURCHASE 01'})
            session=FakeSession();e=self.engine(directory,session,True)
            with self.assertRaisesRegex(seed.Blocked,'Ambiguous'):e.action('new','actor','purchases',{'notes':'UATV1 PURCHASE 01'})
            self.assertEqual(session.calls,[])
    def test_pending_transition_can_only_reconcile_expected_state(self):
        with tempfile.TemporaryDirectory() as directory:
            e=self.engine(directory,FakeSession(error=seed.Blocked('connection lost')))
            with self.assertRaises(seed.Blocked):e.action('confirm','actor','purchases/17/confirm')
            session=FakeSession();e=self.engine(directory,session,True)
            result=e.action('confirm','actor','purchases/17/confirm',reconcile=lambda:{'id':'17','status':'CONFIRMED'})
            self.assertEqual(result['status'],'CONFIRMED');self.assertEqual(session.calls,[])
    def test_payment_recovery_reuses_exact_key_actor_and_payload(self):
        with tempfile.TemporaryDirectory() as directory:
            e=self.engine(directory,FakeSession(error=seed.Blocked('connection lost')))
            with self.assertRaises(seed.Blocked):e.action('pay','actor','sales-orders/17/payments',{'amount':'500','method':'CASH'},payment=True)
            key=e.manifest['operations']['pay']['paymentKey']
            session=FakeSession();e=self.engine(directory,session,True)
            e.action('pay','actor','sales-orders/17/payments',{'amount':'500','method':'CASH'},payment=True)
            self.assertEqual(session.calls[0][-1],{'Idempotency-Key':key})
            with self.assertRaises(seed.Blocked):e.action('pay','actor','sales-orders/17/payments',{'amount':'501','method':'CASH'},payment=True)
    def test_dataset_change_blocks_resume(self):
        with tempfile.TemporaryDirectory() as directory:
            e=self.engine(directory);e.save();d=seed.load_dataset();d['products'][0]['price']='1'
            with self.assertRaises(seed.Blocked):seed.Engine(d,'UATV1',Path(directory),{}, {},True)
    def test_wrong_launcher_target_fails_before_process_or_http(self):
        with tempfile.TemporaryDirectory() as directory:
            proof=Path(directory)/'CSM-Development/backend.json';proof.parent.mkdir()
            seed.write_json(proof,{'url':seed.BASE,'databaseUrl':'jdbc:mysql://127.0.0.1:3306/other'})
            with patch.dict(seed.os.environ,{'LOCALAPPDATA':directory}), patch.object(seed.subprocess,'run') as process:
                with self.assertRaisesRegex(seed.Blocked,'Wrong backend target'):seed.target_proof()
                process.assert_not_called()
    def test_backup_proof_requires_matching_target_dataset_and_hash(self):
        with tempfile.TemporaryDirectory() as directory:
            state=Path(directory);dump=state/'backup.sql';dump.write_text('offline fake backup only')
            proof={'target':'jdbc:mysql://127.0.0.1:3306/computer_store_dev','prefix':'UATV1','history':20,
                   'datasetSha256':seed.hashlib.sha256(seed.DATASET.read_bytes()).hexdigest(),
                   'dump':str(dump),'sha256':seed.hashlib.sha256(dump.read_bytes()).hexdigest()}
            seed.write_json(state/'backup-proof.json',proof);seed.backup_proof(state,'UATV1')
            dump.write_text('changed')
            with self.assertRaisesRegex(seed.Blocked,'Backup file changed'):seed.backup_proof(state,'UATV1')
            proof['target']='other';seed.write_json(state/'backup-proof.json',proof)
            with self.assertRaisesRegex(seed.Blocked,'target/prefix/history'):seed.backup_proof(state,'UATV1')
    def test_complete_runtime_manifest_matches_frozen_approved_policy(self):
        manifest=seed.REPO/'backend/src/main/resources/operations/finalpolicy/v1/approved-grants.tsv'
        actual=(seed.REPO/'scripts/seed/required-grants.tsv').read_text().splitlines()
        self.assertEqual(actual,manifest.read_text().splitlines())
        self.assertEqual(len(actual),81);self.assertEqual(len(set(actual)),81)
        self.assertEqual(len({p.split('\t')[1] for p in actual}),57)
        self.assertIn('ADMIN\tINVENTORY_READ',actual);self.assertIn('SALES_STAFF\tINVENTORY_READ',actual)
        self.assertNotIn('WAREHOUSE_STAFF\tRETURN_READ',actual)
    def test_fake_endpoint_failure_never_leaks_response_data(self):
        error=seed.ApiFailure('POST','/api/v1/auth/login',401,'UNAUTHORIZED')
        self.assertNotIn('password',str(error));self.assertIn('401',str(error))
    def test_out_of_stock_and_low_stock_sales_are_integer_exact(self):
        with tempfile.TemporaryDirectory() as directory:
            e=self.engine(directory);self.assertEqual(e.lines(10),[(38,11),(39,15)])
            self.assertEqual(int(e.data['products'][39]['openingPurchaseQuantity'])+1-15,0)
            self.assertEqual(int(e.data['products'][38]['openingPurchaseQuantity'])-11,2)

if __name__=='__main__':unittest.main()
