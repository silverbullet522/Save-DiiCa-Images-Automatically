// node web/tests/run-node.mjs — the browser tests, run by CI before publishing.
import { runAll } from "./all.js";
import "./shell.test.mjs";

const { total, failed } = await runAll((name, error) => {
  console.log(`${error ? "FAIL" : "ok  "} ${name}`);
  if (error) console.log(`     ${error.stack ?? error}`);
});
console.log(`\n${total - failed}/${total} passed`);
process.exitCode = failed ? 1 : 0;
