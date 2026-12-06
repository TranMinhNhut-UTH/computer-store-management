import newman from 'newman'
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import path from 'node:path'

const root = fileURLToPath(new URL('../', import.meta.url))
const baseUrl = process.env.CSM_API_BASE_URL || 'http://127.0.0.1:15174'
if (process.env.CSM_API_ALLOW_MUTATIONS !== 'true') throw new Error('Set CSM_API_ALLOW_MUTATIONS=true only for the isolated test target')
if (process.env.GITHUB_ACTIONS === 'true') {
  const proof = JSON.parse(readFileSync(process.env.CSM_CI_ATTESTATION, 'utf8'))
  if (proof.schema !== 'csm_ci' || proof.jdbc !== 'jdbc:mysql://127.0.0.1:33306/csm_ci'
      || proof.runId !== process.env.GITHUB_RUN_ID || proof.baseUrl !== baseUrl) throw new Error('CI bootstrap attestation mismatch')
} else {
  // A local HTTP URL alone is not proof that its backend is isolated. Verify the demo's actual named pipe/datadir.
  const code = `import sys,json; sys.path.insert(0,'scripts/demo'); import demo; p=json.loads(demo.CONFIG.read_text())['pipe']; c=[str(demo.Path(demo.DEFAULT_MYSQL)/'bin/mysql.exe'),'--no-defaults','--protocol=PIPE','--socket='+p,'--user=root']; demo.check(demo.mysql_identity(c,p),'Unexpected MySQL target'); r=json.loads(demo.READY.read_text()); print(json.dumps([r['frontend'],r['health'].removesuffix('/api/health')]))`
  const proof = spawnSync(process.env.CSM_PYTHON || 'python', ['-c', code], { cwd: root, encoding: 'utf8', timeout: 10000,
    env: { ...process.env, PYTHONDONTWRITEBYTECODE: '1' } })
  if (proof.status !== 0 || !JSON.parse(proof.stdout).includes(baseUrl)) throw new Error('A verified running CSM demo is required locally')
}
const password = process.env.CSM_TEST_PASSWORD || (!process.stdin.isTTY ? readFileSync(0, 'utf8').trim() : '')
if (!password) throw new Error('Supply the demo-only password through private process environment or stdin; never CLI arguments')
const collection = JSON.parse(readFileSync(new URL('CSM.postman_collection.json', import.meta.url)))
const environment = JSON.parse(readFileSync(new URL('CSM-Demo.postman_environment.json', import.meta.url)))
const reports = fileURLToPath(new URL('reports/', import.meta.url))
mkdirSync(reports, { recursive: true })
newman.run({ collection, environment, bail: true, timeoutRequest: 15000, reporters: ['cli'],
  reporter: { cli: { noConsole: true } },
  envVar: [{ key: 'baseUrl', value: baseUrl }, { key: 'testPassword', value: password },
    { key: 'isolationAcknowledgement', value: 'I_ACCEPT_ISOLATED_CSM_TEST_DB' }],
}, (error, summary) => {
  // Never serialize the raw Newman summary: it contains login bodies, CSRF tokens and cookies.
  // sendRequest executions can share their parent item/assertions. Count each primary item once.
  const unique = new Map((summary?.run.executions || []).map(e => [e.item.id + ':' + e.cursor.iteration, e]))
  const executions = [...unique.values()].map(e => ({ name: e.item.name,
    status: e.response?.code, assertions: (e.assertions || []).map(a => ({ name: a.assertion, passed: !a.error, skipped: !!a.skipped })) }))
  const expectedItems = collection.item.reduce((sum, folder) => sum + folder.item.length, 0)
  const result = { stats: summary?.run.stats, failed: !!error || !!summary?.run.failures.length
    || executions.length !== expectedItems || executions.some(e => e.assertions.some(a => a.skipped)), executions }
  writeFileSync(path.join(reports, 'newman.json'), JSON.stringify(result, null, 2))
  const escape = s => String(s).replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('"', '&quot;')
  const assertions = executions.flatMap(e => e.assertions.map(a => ({ ...a, request: e.name })))
  const runnerFailure = !!error || (result.failed && !assertions.some(a => !a.passed))
  writeFileSync(path.join(reports, 'newman.xml'), `<?xml version="1.0"?><testsuite name="CSM Newman" tests="${assertions.length + (runnerFailure ? 1 : 0)}" failures="${assertions.filter(a => !a.passed).length + (runnerFailure ? 1 : 0)}">`
    + assertions.map(a => `<testcase classname="${escape(a.request)}" name="${escape(a.name)}">${a.passed ? '' : '<failure message="Assertion failed; no response/secrets exported"/>'}</testcase>`).join('')
    + (runnerFailure ? '<testcase name="Runner"><failure message="Newman execution incomplete or failed"/></testcase>' : '') + '</testsuite>')
  writeFileSync(path.join(reports, 'newman-cli.txt'), executions.map(e => `${e.status ?? 'ERROR'} ${e.name}: ${e.assertions.filter(a => a.passed).length}/${e.assertions.length}`).join('\n') + '\n')
  console.log(`Safe reports: ${executions.length} collection requests / ${summary?.run.stats.requests.total} HTTP requests / ${summary?.run.stats.assertions.total} assertions / ${result.failed ? 'FAIL' : 'PASS'}`)
  process.exitCode = result.failed ? 1 : 0
})
