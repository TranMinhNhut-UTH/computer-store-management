import { defineConfig } from 'vitest/config'

export default defineConfig({
  test: {
    include: ['ci/*.vitest.mjs'],
    testTimeout: 180000,
    reporters: ['default', 'junit'],
    outputFile: { junit: 'reports/vitest.xml' },
  },
})
