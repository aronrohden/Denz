import { spawnSync } from "node:child_process";
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";

const instrumentationClass = "dk.rohden.denz.ThemeStartupOrchestratorTest";
const seedTest = "test13_seedDeviceRestartSettings";
const verifyTest = "test14_verifyDeviceRestartSettingsInFreshProcess";
const apiLevel = "31";
const bootTimeoutMillis = 180_000;
const commandTimeoutMillis = 600_000;

export function gradleTestArguments(testMethod) {
  return [
    ":app:connectedAndroidTest",
    "-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true",
    `-Pandroid.testInstrumentationRunnerArguments.class=${instrumentationClass}#${testMethod}`,
  ];
}

export async function runDeviceRestartVerification({ serial, runAdb, runGradle, waitForBoot }) {
  if (!serial) throw new Error("Specify the API 31 emulator serial with --serial or ANDROID_SERIAL.");
  if (!/^emulator-\d+$/.test(serial)) throw new Error("Specify an emulator serial (emulator-<port>).");

  try {
    const avd = (await runAdb(["-s", serial, "emu", "avd", "name"])).trim().split(/\s+/)[0];
    if (avd !== "denz_phone_api31") {
      throw new Error("Use the denz_phone_api31 AVD for device-restart verification.");
    }

    const detectedApiLevel = (await runAdb(["-s", serial, "shell", "getprop", "ro.build.version.sdk"])).trim();
    if (detectedApiLevel !== apiLevel) {
      throw new Error(`Device ${serial} must run API ${apiLevel}; found API ${detectedApiLevel || "unknown"}.`);
    }

    await runGradle(gradleTestArguments(seedTest));
    await runAdb(["-s", serial, "reboot"]);
    await waitForBoot(serial);
    await runGradle(gradleTestArguments(verifyTest));
  } finally {
    await runAdb(["kill-server"]);
  }
}

async function waitForDeviceBoot(serial, runAdb) {
  await runAdb(["-s", serial, "wait-for-device"]);
  const deadline = Date.now() + bootTimeoutMillis;
  while (Date.now() < deadline) {
    const bootCompleted = (await runAdb(["-s", serial, "shell", "getprop", "sys.boot_completed"])).trim();
    if (bootCompleted === "1") return;
    await new Promise((resolve) => setTimeout(resolve, 1_000));
  }
  throw new Error(`Device ${serial} did not finish booting within ${bootTimeoutMillis / 1_000} seconds.`);
}

function runProcess(command, args, env = process.env) {
  const isWindowsBatchFile = process.platform === "win32" && command.endsWith(".bat");
  const processCommand = isWindowsBatchFile ? process.env.ComSpec ?? "cmd.exe" : command;
  const processArgs = isWindowsBatchFile
    ? ["/d", "/c", [resolve(command), ...args].join(" ")]
    : args;
  const result = spawnSync(processCommand, processArgs, {
    cwd: process.cwd(),
    encoding: "utf8",
    env,
    timeout: commandTimeoutMillis,
  });
  if (result.stdout) process.stdout.write(result.stdout);
  if (result.stderr) process.stderr.write(result.stderr);
  if (result.error) throw result.error;
  if (result.status !== 0) {
    throw new Error(`${command} ${args.join(" ")} exited with status ${result.status}.`);
  }
  return result.stdout ?? "";
}

async function main() {
  const serialArgument = process.argv.indexOf("--serial");
  const serial = serialArgument >= 0 ? process.argv[serialArgument + 1] : process.env.ANDROID_SERIAL;
  const runAdb = (args) => runProcess("adb", args);
  const gradlew = process.platform === "win32" ? "gradlew.bat" : "./gradlew";
  const runGradle = (args) => runProcess(gradlew, args, { ...process.env, ANDROID_SERIAL: serial });
  await runDeviceRestartVerification({
    serial,
    runAdb,
    runGradle,
    waitForBoot: (deviceSerial) => waitForDeviceBoot(deviceSerial, runAdb),
  });
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch((error) => {
    console.error(error.message);
    process.exitCode = 1;
  });
}
