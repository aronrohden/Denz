import assert from "node:assert/strict";
import test from "node:test";
import { runDeviceRestartVerification } from "./verify-device-restart.mjs";

function recordingRun({ apiLevel = "31", serial = "emulator-5554", avd = "denz_phone_api31" } = {}) {
  const events = [];
  const run = () =>
    runDeviceRestartVerification({
      serial,
      runAdb: async (args) => {
        events.push(["adb", ...args]);
        return args[2] === "emu" ? `${avd}\nOK` : apiLevel;
      },
      runGradle: async (args) => events.push(["gradle", ...args]),
      waitForBoot: async (serial) => events.push(["boot", serial]),
    });
  return { events, run };
}

test("seeds settings, reboots the API 31 emulator and verifies them in a fresh process", async () => {
  const { events, run } = recordingRun();
  await run();

  assert.deepEqual(events, [
    ["adb", "-s", "emulator-5554", "emu", "avd", "name"],
    ["adb", "-s", "emulator-5554", "shell", "getprop", "ro.build.version.sdk"],
    [
      "gradle",
      ":app:connectedAndroidTest",
      "-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true",
      "-Pandroid.testInstrumentationRunnerArguments.class=dk.rohden.denz.ThemeStartupOrchestratorTest#test13_seedDeviceRestartSettings",
    ],
    ["adb", "-s", "emulator-5554", "reboot"],
    ["boot", "emulator-5554"],
    [
      "gradle",
      ":app:connectedAndroidTest",
      "-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true",
      "-Pandroid.testInstrumentationRunnerArguments.class=dk.rohden.denz.ThemeStartupOrchestratorTest#test14_verifyDeviceRestartSettingsInFreshProcess",
    ],
    ["adb", "kill-server"],
  ]);
});

test("refuses a device that is not API 31 and still stops the adb server", async () => {
  const { events, run } = recordingRun({ apiLevel: "37" });
  await assert.rejects(run, /must run API 31; found API 37/);
  assert.deepEqual(events.at(-1), ["adb", "kill-server"]);
  assert.ok(!events.some((event) => event.includes("reboot")));
});

test("rejects physical devices before issuing any commands", async () => {
  const { events, run } = recordingRun({ serial: "physical-device" });
  await assert.rejects(run, /Specify an emulator serial/);
  assert.deepEqual(events, []);
});

test("refuses a different AVD before seeding or rebooting it", async () => {
  const { events, run } = recordingRun({ avd: "another_avd" });
  await assert.rejects(run, /Use the denz_phone_api31 AVD/);
  assert.deepEqual(events, [
    ["adb", "-s", "emulator-5554", "emu", "avd", "name"],
    ["adb", "kill-server"],
  ]);
});

test("requires a serial", async () => {
  await assert.rejects(
    runDeviceRestartVerification({ runAdb: async () => "", runGradle: async () => {}, waitForBoot: async () => {} }),
    /Specify the API 31 emulator serial/,
  );
});
