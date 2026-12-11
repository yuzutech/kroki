// Loading the native addon is the only reason the `vega` binary needs the FFI permission.
// It must be loaded before the permission is revoked.
import "canvas";

/**
 * Revokes the FFI permission for the rest of the process lifetime.
 *
 * Deno requires `--allow-ffi` to load the native addon of `canvas`, but FFI also gives access to
 * `Deno.dlopen`, that is to any function of any shared library (`system()` in the libc, for
 * instance). A specification that escapes the Vega expression sandbox would therefore be able to
 * execute arbitrary commands, although the binary has no other permission (no file system, no
 * network, no subprocess).
 *
 * Once the addon is loaded, the permission is no longer needed, so it must be dropped before any
 * (untrusted) specification is parsed. A revoked permission cannot be granted again because the
 * binary is compiled with `--no-prompt` (and does not run in a terminal anyway).
 *
 * @returns {Promise<void>}
 */
export async function dropFfiPermission() {
  const status = await Deno.permissions.revoke({ name: "ffi" });
  if (status.state === "granted") {
    throw new Error("Unable to revoke the FFI permission.");
  }
}
