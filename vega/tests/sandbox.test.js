"use strict";

import { describe, it } from "node:test";
import { deepEqual, throws } from "node:assert";

import { convert } from "../src/convert.js";
import { dropFfiPermission } from "../src/sandbox.js";

describe("#dropFfiPermission", function () {
  const spec = JSON.stringify({
    $schema: "https://vega.github.io/schema/vega/v6.json",
    width: 100,
    height: 50,
    marks: [
      {
        type: "text",
        encode: {
          enter: {
            text: { value: "Kroki" },
            x: { value: 10 },
            y: { value: 20 },
          },
        },
      },
    ],
  });

  // a single test because the steps must run in order (and revoking a permission cannot be undone)
  it("should revoke the FFI permission and still convert a specification", async function () {
    deepEqual((await Deno.permissions.query({ name: "ffi" })).state, "granted");
    await dropFfiPermission();
    deepEqual(
      (await Deno.permissions.query({ name: "ffi" })).state === "granted",
      false,
    );
    throws(
      () =>
        Deno.dlopen("libc.so.6", {
          getpid: { parameters: [], result: "i32" },
        }),
      { name: "NotCapable" },
    );
    for (const format of ["svg", "png", "pdf"]) {
      const result = await convert(spec, {
        specFormat: "default",
        safeMode: "secure",
        format,
      });
      deepEqual(result.length > 100, true, `unable to convert to ${format}`);
    }
  });
});
