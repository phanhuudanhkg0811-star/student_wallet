import assert from "node:assert/strict";
import { it as test } from "node:test";

export const expect = (actual: any) => ({
  toBe: (expected: unknown) => assert.equal(actual, expected),
  toBeNull: () => assert.equal(actual, null),
  toEqual: (expected: unknown) => assert.deepEqual(actual, expected),
  /** Checks only the listed fields. */
  toMatchObject: (expected: object) => assert.partialDeepStrictEqual(actual, expected),
  notToMatch: (pattern: RegExp) => assert.doesNotMatch(actual, pattern),
});

/** Runs one named test per case. An array is passed as separate arguments. */
function each(cases: readonly unknown[]) {
  return (name: string, check: (...args: any[]) => unknown) => {
    for (const value of cases) {
      test(`${name} ${JSON.stringify(value)}`, async () => {
        await check(...(Array.isArray(value) ? value : [value]));
      });
    }
  };
}

export const it = Object.assign(
  (name: string, check: () => unknown) => void test(name, async () => { await check(); }), { each });
