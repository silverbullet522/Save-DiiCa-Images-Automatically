// A tiny test harness shared by the browser runner (index.html) and Node (run-node.mjs).

export const tests = [];

export function test(name, body) {
  tests.push({ name, body });
}

const show = (value) => {
  try {
    return JSON.stringify(value, (_, inner) =>
      inner instanceof Map ? Object.fromEntries(inner) : inner instanceof Set ? [...inner] : inner);
  } catch {
    return String(value);
  }
};

export function assertEqual(actual, expected, label = "") {
  const left = show(actual);
  const right = show(expected);
  if (left !== right) throw new Error(`${label ? label + ": " : ""}expected ${right}, got ${left}`);
}

export function assertTrue(value, label = "expected true") {
  if (!value) throw new Error(label);
}

export async function assertRejects(promise, check) {
  try {
    await promise;
  } catch (error) {
    if (check) check(error);
    return error;
  }
  throw new Error("expected an error");
}

/** Run every registered test; report(name, error|null) is called for each. */
export async function runAll(report) {
  let failed = 0;
  for (const { name, body } of tests) {
    try {
      await body();
      report(name, null);
    } catch (error) {
      failed += 1;
      report(name, error);
    }
  }
  return { total: tests.length, failed };
}

const encoder = new TextEncoder();

/** A reply for FakeFetch: body bytes or text, MIME type, status, and a body that fails once read. */
export function reply(body, { mime = "image/jpeg", status = 200, failOnce = false } = {}) {
  const bytes = typeof body === "string" ? encoder.encode(body) : body;
  return { bytes, mime, status, failOnce };
}

export const json = (value) => reply(typeof value === "string" ? value : JSON.stringify(value), { mime: "application/json" });

/** An in-process fetch: every request is recorded and answered by route(url, init). */
export class FakeFetch {
  constructor(route) {
    this.route = route;
    this.requests = [];
    this.fetch = async (url, init = {}) => {
      if (init.signal?.aborted) throw new DOMException("Aborted", "AbortError");
      this.requests.push({ url: String(url), init, body: init.body ?? "" });
      const answer = await this.route(String(url), init);
      const headers = new Headers({ "Content-Type": answer.mime, "Content-Length": String(answer.bytes.length) });
      return {
        ok: answer.status >= 200 && answer.status < 300,
        status: answer.status,
        headers,
        async text() {
          return new TextDecoder().decode(answer.bytes);
        },
        async arrayBuffer() {
          if (answer.failOnce) throw new TypeError("connection interrupted");
          return answer.bytes.slice().buffer;
        },
      };
    };
  }

  urls() {
    return this.requests.map((request) => request.url);
  }

  header(index, name) {
    return this.requests[index].init.headers?.[name] ?? null;
  }

  variables(index) {
    return JSON.parse(this.requests[index].body).variables;
  }
}

export const noPause = async () => {};
