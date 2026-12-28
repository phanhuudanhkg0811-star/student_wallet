#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";

const ROOT = process.cwd();
const MODULES = [
  "app",
  "core",
  "feature/assistant",
  "feature/budget",
  "feature/group",
  "feature/scanner",
  "feature/security",
  "feature/transaction",
];
const LOCALES = ["de", "en", "es", "fr", "ja", "ko", "pt", "th", "zh-rCN"];

const STRING_TAG_RE = /<string\b([^>]*)>([\s\S]*?)<\/string>/g;
const NAME_ATTR_RE = /\bname="([^"]+)"/;
const NON_TRANSLATABLE_RE = /\btranslatable="false"/;
const UNFORMATTED_RE = /\bformatted="false"/;
const FORMAT_SPEC_RE = /%%|%(\d+\$)?[-+# 0,(]*\d*(\.\d+)?[sdfoxXeEgGaAbBhHcCtT]/g;

function parseStrings(filePath) {
  const xml = fs.readFileSync(filePath, "utf8");
  const stripped = xml.replace(/<!--[\s\S]*?-->/g, "");
  const entries = new Map();
  STRING_TAG_RE.lastIndex = 0;
  let match;
  while ((match = STRING_TAG_RE.exec(stripped)) !== null) {
    const attrs = match[1];
    const body = match[2];
    if (NON_TRANSLATABLE_RE.test(attrs)) continue;
    const nameMatch = NAME_ATTR_RE.exec(attrs);
    if (!nameMatch) continue;
    entries.set(nameMatch[1], { body, formatted: !UNFORMATTED_RE.test(attrs) });
  }
  return entries;
}

function extractSpecifiers(value) {
  const specs = [];
  FORMAT_SPEC_RE.lastIndex = 0;
  let match;
  while ((match = FORMAT_SPEC_RE.exec(value)) !== null) {
    if (match[0] === "%%") continue;
    specs.push(match[0]);
  }
  return specs.sort();
}

const errors = [];
let checkedFiles = 0;
let checkedKeys = 0;

for (const mod of MODULES) {
  const resDir = path.join(ROOT, mod, "src", "main", "res");
  const baseDir = path.join(resDir, "values");
  if (!fs.existsSync(baseDir)) {
    errors.push(`${mod}: missing base values/ directory`);
    continue;
  }

  const stringFiles = fs
    .readdirSync(baseDir)
    .filter((f) => f.startsWith("strings") && f.endsWith(".xml"))
    .sort();

  for (const file of stringFiles) {
    const basePath = path.join(baseDir, file);
    const baseEntries = parseStrings(basePath);
    checkedFiles += 1;
    checkedKeys += baseEntries.size;

    for (const locale of LOCALES) {
      const locRel = `${mod}/src/main/res/values-${locale}/${file}`;
      const locPath = path.join(resDir, `values-${locale}`, file);
      if (!fs.existsSync(locPath)) {
        errors.push(`${locRel}: missing locale file`);
        continue;
      }

      const locEntries = parseStrings(locPath);

      for (const key of baseEntries.keys()) {
        if (!locEntries.has(key)) {
          errors.push(`${locRel}:${key}: missing key`);
        }
      }

      for (const key of locEntries.keys()) {
        if (!baseEntries.has(key)) {
          errors.push(`${locRel}:${key}: extra key not in values/${file}`);
        }
      }

      for (const [key, baseEntry] of baseEntries.entries()) {
        if (!locEntries.has(key)) continue;
        const locEntry = locEntries.get(key);
        if (!baseEntry.formatted && !locEntry.formatted) continue;
        const baseSpecs = baseEntry.formatted ? extractSpecifiers(baseEntry.body) : [];
        const locSpecs = locEntry.formatted ? extractSpecifiers(locEntry.body) : [];
        if (baseSpecs.join(",") !== locSpecs.join(",")) {
          errors.push(
            `${locRel}:${key}: format specifier mismatch (base=[${baseSpecs.join(", ")}] vs ${locale}=[${locSpecs.join(", ")}])`
          );
        }
      }
    }
  }
}

if (errors.length > 0) {
  console.error(`10-LOCALE PARITY FAILED (${errors.length} issue(s)):`);
  for (const err of errors) {
    console.error(`  - ${err}`);
  }
  process.exit(1);
}

console.log(
  `10-LOCALE PARITY OK (${MODULES.length} modules, ${checkedFiles} base files, ${checkedKeys} translatable keys x ${LOCALES.length + 1} locales)`
);
