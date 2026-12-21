import { spawnSync } from "node:child_process";
import { pathToFileURL } from "node:url";

const appId = "dk.rohden.denz";
const apk = "app/build/outputs/apk/debug/app-debug.apk";
const roomQuery = [
  "SELECT id FROM user_profile WHERE deleted_at IS NULL AND display_name = 'Aron';",
  "SELECT id FROM user_preferences WHERE deleted_at IS NULL AND weight_unit = 'lb' AND distance_unit = 'mi';",
].join(" ");
const idPattern = /^[a-f0-9-]{36}$/;

// Run from android/ with the debug APK built and ANDROID_SERIAL set to the test emulator.
export function verifyInstallReplace({ serial, ci = false, runAdb, runMaestro }) {
  if (!/^emulator-\d+$/.test(serial ?? "")) throw new Error("Set ANDROID_SERIAL to the test emulator.");
  const adb = (...args) => runAdb(["-s", serial, ...args]).trim();
  if (!ci && adb("emu", "avd", "name").split(/\s+/)[0] !== "denz_phone_api31") {
    throw new Error("Use the denz_phone_api31 AVD for local verification.");
  }
  const expectedApi = ci ? "37" : "31";
  if (adb("shell", "getprop", "ro.build.version.sdk") !== expectedApi) {
    throw new Error(`Install-replace verification requires an API ${expectedApi} emulator.`);
  }

  const readStoredState = () => {
    // lb and mi are regional defaults on some test images; UI values alone cannot prove these rows survived.
    const ids = adb("shell", `run-as ${appId} sqlite3 -readonly databases/denz.db "${roomQuery}"`).split(/\s+/);
    if (ids.length !== 2 || !ids.every((id) => idPattern.test(id))) {
      throw new Error("Room must contain the seeded profile and unit preferences.");
    }
    const preferences = adb(
      "shell", "run-as", appId, "base64", "files/datastore/device_preferences.preferences_pb",
    );
    if (!preferences) throw new Error("DataStore must contain the seeded device preferences.");
    return { ids, preferences };
  };
  const readVersion = () => {
    const pkg = adb("shell", "dumpsys", "package", appId);
    const code = pkg.match(/^\s*versionCode=(\d+)/m)?.[1];
    const name = pkg.match(/^\s*versionName=(\S+)/m)?.[1];
    if (!code || !name) throw new Error("Could not read the installed debug package version.");
    return `${name} (${code})`;
  };
  const install = () => {
    const output = adb("install", "-r", apk);
    if (!output.split(/\r?\n/).includes("Success")) throw new Error(`APK installation failed: ${output}`);
  };
  const runFlow = (phase) => runMaestro([
    `--device=${serial}`, "test", `--test-output-dir=build/maestro-results/install-replace-${phase}`,
    `maestro/install-replace/${phase}.yaml`,
  ]);
  const previousNightMode = adb("shell", "cmd", "uimode", "night").match(/^Night mode: (auto|yes|no|custom)$/)?.[1];
  if (!previousNightMode) throw new Error("Could not read the emulator's night mode.");
  try {
    adb("shell", "cmd", "uimode", "night", "no");
    install();
    const version = readVersion();
    runFlow("seed");
    const before = readStoredState();

    install();
    if (readVersion() !== version) throw new Error("Package version changed during install-replace.");
    const after = readStoredState();
    if (!before.ids.every((id, index) => id === after.ids[index])) {
      throw new Error("Room recreated the profile or preference row during install-replace.");
    }
    if (before.preferences !== after.preferences) {
      throw new Error("DataStore contents changed during install-replace.");
    }
    runFlow("verify");
    if (adb("shell", "cmd", "uimode", "night") !== "Night mode: no") {
      throw new Error("The emulator did not keep the light system mode.");
    }
    const top = adb("shell", "dumpsys", "activity", "top");
    const denzActivity = top.split(/^\s*ACTIVITY /m).find((activity) => activity.startsWith(`${appId}/`));
    const config = denzActivity?.match(/^\s*mCurrentConfig=\{([^\r\n]*)/m)?.[1];
    if (!config?.split(/\s+/).includes("night")) throw new Error("Denz is not running in the dark configuration.");
    return version;
  } finally {
    adb("shell", "cmd", "uimode", "night", previousNightMode);
  }
}

function runProcess(command, args, { showOutput = false } = {}) {
  const result = spawnSync(command, args, {
    encoding: "utf8",
    timeout: 300_000,
    stdio: showOutput ? "inherit" : "pipe",
  });
  if (result.error) throw result.error;
  if (result.status !== 0) {
    const details = [result.stdout, result.stderr].filter(Boolean).join("\n").trim();
    throw new Error(`${command} exited with status ${result.status ?? result.signal}. ${details}`.trim());
  }
  return result.stdout ?? "";
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    const version = verifyInstallReplace({
      serial: process.env.ANDROID_SERIAL,
      ci: process.env.GITHUB_ACTIONS === "true",
      runAdb: (args) => runProcess("adb", args),
      runMaestro: (args) => process.platform === "win32"
        ? runProcess(process.env.ComSpec ?? "cmd.exe", ["/d", "/c", "maestro.bat", ...args], { showOutput: true })
        : runProcess("maestro", args, { showOutput: true }),
    });
    console.log(`Settings survived replacement with the same signed debug APK, version ${version}.`);
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
