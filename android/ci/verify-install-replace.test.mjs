import assert from "node:assert/strict";
import test from "node:test";
import { verifyInstallReplace } from "./verify-install-replace.mjs";

const seededRows = "77777777-7777-4777-8777-777777777777\n88888888-8888-4888-8888-888888888888";
const fixtureApk = "app/build/outputs/apk/debug/app-debug.apk";
const lightMode = "shell cmd uimode night no";
const restoreMode = "shell cmd uimode night auto";

function recordingRun({
  serial = "emulator-5554",
  avd = "denz_phone_api31",
  afterRows = seededRows,
  afterPreferences = "cHJlZnM=",
  afterVersionCode = 1,
  appMode = "night",
} = {}) {
  const events = [];
  let installed = 0;
  let nightMode = "auto";
  const run = () => verifyInstallReplace({
    serial,
    runAdb: ([selector, device, ...args]) => {
      assert.equal(selector, "-s");
      assert.equal(device, serial);
      const command = args.join(" ");
      events.push(command);
      switch (command) {
        case "emu avd name": return `${avd}\nOK`;
        case "shell getprop ro.build.version.sdk": return "31";
        case "shell cmd uimode night": return `Night mode: ${nightMode}`;
        case lightMode: nightMode = "no"; return "";
        case restoreMode: nightMode = "auto"; return "";
        case `install -r ${fixtureApk}`:
          installed++;
          return "Performing Streamed Install\nSuccess";
        case "shell dumpsys package dk.rohden.denz":
          return `    versionCode=${installed === 1 ? 1 : afterVersionCode} minSdk=31\n    versionName=0.1.0`;
        case "shell run-as dk.rohden.denz base64 files/datastore/device_preferences.preferences_pb":
          return installed === 1 ? "cHJlZnM=" : afterPreferences;
        case "shell dumpsys activity top":
          return `  ACTIVITY launcher/.Launcher pid=123\n    mCurrentConfig={port night ...}
  ACTIVITY dk.rohden.denz/.MainActivity pid=456\n    mCurrentConfig={port ${appMode} ...}`;
        default:
          assert.match(command, /^shell run-as dk\.rohden\.denz sqlite3 -readonly databases\/denz\.db /);
          return installed === 1 ? seededRows : afterRows;
      }
    },
    runMaestro: ([device, command, _outputDir, flow]) => {
      assert.equal(device, `--device=${serial}`);
      assert.equal(command, "test");
      events.push(flow);
    },
  });
  return { events, run };
}

test("seeds between installs of the same APK, re-reads storage, and verifies after replacement", () => {
  const { events, run } = recordingRun();
  assert.equal(run(), "0.1.0 (1)");

  assert.deepEqual(events.filter((event) =>
    event.startsWith("install ") || event.includes("run-as") || event.endsWith(".yaml")
  ).map((event) => event.includes("sqlite3") ? "read Room" : event.includes("base64") ? "read DataStore" : event), [
    `install -r ${fixtureApk}`,
    "maestro/install-replace/seed.yaml",
    "read Room",
    "read DataStore",
    `install -r ${fixtureApk}`,
    "read Room",
    "read DataStore",
    "maestro/install-replace/verify.yaml",
  ]);
  assert.equal(events.at(-1), restoreMode);
});

test("rejects missing or recreated rows even if the UI could display the desired defaults", () => {
  assert.throws(recordingRun({ afterRows: "" }).run, /must contain the seeded profile and unit preferences/);
  assert.throws(recordingRun({ afterRows: seededRows.replace("77777777", "99999999") }).run, /Room recreated/);
});

test("checks the stored device preferences, package version and effective Denz configuration", () => {
  assert.throws(recordingRun({ afterPreferences: "b3RoZXI=" }).run, /DataStore contents changed/);
  assert.throws(recordingRun({ afterVersionCode: 2 }).run, /Package version changed/);
  const lightApp = recordingRun({ appMode: "notnight" });
  assert.throws(lightApp.run, /not running in the dark configuration/);
  assert.equal(lightApp.events.at(-1), restoreMode);
});

test("refuses physical devices and other local AVDs before changing state", () => {
  const physical = recordingRun({ serial: "physical-device" });
  assert.throws(physical.run, /Set ANDROID_SERIAL/);
  assert.deepEqual(physical.events, []);
  const otherAvd = recordingRun({ avd: "different_avd" });
  assert.throws(otherAvd.run, /denz_phone_api31/);
  assert.deepEqual(otherAvd.events, ["emu avd name"]);
});
