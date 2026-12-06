import { test, expect } from 'vitest'
import { spawnSync } from 'node:child_process'
import { mkdirSync, readFileSync } from 'node:fs'

// Preserve the existing node:test suite and its isolation; do not silently replace its 182 assertions with a new runner.
test('existing frontend regression suite passes without skips', () => {
  mkdirSync('reports', { recursive: true })
  const result = spawnSync(process.execPath, ['--test',
    '--test-reporter=spec', '--test-reporter-destination=stdout',
    '--test-reporter=junit', '--test-reporter-destination=reports/node-tests.xml'],
  { encoding: 'utf8', timeout: 150000, maxBuffer: 8 * 1024 * 1024 })
  expect(result.error, 'Node test process must finish').toBeUndefined()
  expect(result.status, result.stdout + result.stderr).toBe(0)
  const xml = readFileSync('reports/node-tests.xml', 'utf8')
  expect(xml).toContain('<testcase')
  expect(xml).not.toContain('<failure')
  expect(xml).not.toContain('<skipped')
})
