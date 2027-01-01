# Design

## Context

See `proposal.md` for the motivation. Everything that stops the owner tooling on Linux sits in a few places:

| Place | Today | On Linux |
|---|---|---|
| `check-common.ps1`, shell check | Refuses every system but Windows; looks for Terraform CLI configuration under `%APPDATA%` | Refused; `$env:APPDATA` is empty |
| `check-common.ps1`, private path check | Windows identity and access list | `WindowsIdentity` throws, `Get-Acl` does not exist |
| `apply-dev.ps1` and the checks, held files | A file held with read sharing cannot be written, replaced or deleted | The hold binds nobody: any program can write or delete the file |
| `bootstrap-check.ps1`, inside-the-clone check | Compares with a backslash | Never matches |
| `verify.ps1` checks that skip the shell check (`StateStorage`, `GitHub`, `Preflight`, `Recovery`, `NoStateRole`) | No system check at all | Already start, also on macOS |
| `fixtures-*.ps1` | `.cmd` stand-ins for `az`, `gh` and Terraform, `;` in `PATH`, `TMP`, access lists, junctions | Stand-ins are ignored, so the real commands would be found |

Today the shell check stops the script cases before they reach `az` or `gh`. Once it accepts Linux, a case with an ignored stand-in would run the real command under the owner's sign-in. That decides the order of the work.

**Measured on the server** (Ubuntu 26.04, PowerShell 7.7.1, 2027-01-01, throwaway probes outside the repository):

| Question | Result |
|---|---|
| Mode of a folder created without a mode | `0755`; files follow the umask (`0644`) |
| Mode of a folder created with mode `0700` | Only the last folder gets it; missing parents get `0755` |
| Mode of a folder from `CreateTempSubdirectory` | `0700`, whatever the parent allows. It uses `TMPDIR`; a linked `TMPDIR` stays in the returned path |
| Owner and mode in PowerShell | `UnixStat.UserId` and `GetUnixFileMode` work, also for folders of other users |
| File held with read sharing | `sh`, .NET append and delete all succeed |
| File opened without sharing by two PowerShell processes | The second open fails |
| The first process is killed while its child still runs | The next open succeeds |
| The same with `DOTNET_SYSTEM_IO_DISABLEFILELOCKING=1` | No lock at all, also within one process |
| Ctrl+C while a child saves for 2 s | The child gets the signal and finishes; the command waits for it |
| Local application data folder is missing | The lookup returns an empty path, unless asked to create it |
| Where Terraform 1.14.9 reads CLI configuration | `~/.terraformrc`, `~/.terraform.d/*.tfrc` and `*.tfrc.json`, from `HOME`; not `~/terraform.rc` |
| `curl` 8.18.0 with OpenSSL 3.5.5 against a local server | Completes TLS 1.0 and 1.1, and reports the offer and the peer's `protocol version` alert in the form `tls-posture.ps1` requires |
| `test-scanners.ps1`, `test-authority.ps1 -CheckPlanPolicy`, `test-mutations.ps1`, run with `az` and `gh` blocked | All pass unchanged, so the gap is only the owner tooling |
| A `.cmd` or a non-executable stand-in | Is not a replacement: the first is ignored for `az`, the second is found but cannot run |

## Goals / Non-Goals

**Goals:**
- One code path for both systems, with a branch only where the operating system gives different means.
- Every branch has its own real test on its system.

**Non-Goals:**
- Equal strength of file holds on both systems. Linux has no mandatory locks.
- A layer that abstracts the operating system.
- Protection against root, administrators or programs running under the owner's own account.

## Decisions

### D1. Tests cannot reach the real sign-in, before anything else changes

- **Suite-wide refusal.** `test-owner.ps1` puts a private folder first on `PATH` with an `az` and a `gh` that record the call and fail. In the suite's own process, `az` and `gh` are also functions that throw, as `terraform` already is. A case that forgets its stand-in hits these, never the real command. The suite fails if a refused command was called, even if the case swallowed the error.
- **One helper for stand-ins** writes a `.cmd` on Windows and an executable `sh` script on Linux, puts its folder first on `PATH` with the system's separator, and throws unless a new PowerShell process resolves the name to that file. It replaces the hand-written stand-ins in the four fixture files. The pattern is the one in `test-tls-posture.ps1`.
- Real Terraform stays reachable, because the pinned cases need it. They use local state and built-in resources, and a stray Azure backend would call the refused `az`.
- This lands and is proven on Linux while the shell check still refuses Linux.

*Alternative:* empty `AZURE_CONFIG_DIR` and `GH_CONFIG_DIR`. Rejected as the main protection: the shell check refuses every `AZURE_` variable, so they cannot be set for the script cases. Until D1 is proven, no one runs owner cases on a signed-in Linux machine except with `-CaseFilter` on the D1 cases.

### D2. The shell check accepts Windows and Linux

- The system check moves into `Assert-OwnerShell`, which every check and the apply command already call first. Checks that had none now refuse macOS. Anything but Windows or Linux gives `Unsupported operating system.`
- On Linux the Terraform configuration paths are those in the table above, resolved from `HOME` at the time of the check, as Terraform does. A `~/.terraform.d` without such files is accepted; the server has one. Windows keeps its paths.
- "Linux" means any Linux with PowerShell 7.4 or later; Ubuntu 26.04 is the tested one. A file system that ignores modes fails the private path check.

### D3. A private folder on Linux is one that only its owner can open

- **Creation.** The apply folder `~/.local/share/Denz/apply-dev` and its folder per root are each created with mode `0700`. The local application data folder is created if missing. Checks keep using `CreateTempSubdirectory`.
- **Verification.** These top folders must not be links, must belong to the current user and must themselves have no group or other permissions. An existing folder that fails is refused, never repaired.
- **Files and subfolders** need the current user as owner and an owner-only folder at or above them, with every folder in between owned by the same user. Requiring a private mode on each file was rejected: Terraform, Git and PowerShell create them with the umask, and no other user can reach a file below a `0700` folder. The protected check also creates ordinary subfolders in its temporary folder.
- Extended access lists need no check: their entries are limited by the group bits, which are zero.
- On both systems the temporary folder is checked for links before anything is written into it. The inside-the-clone check compares with the system's separator, and case-sensitively on Linux.
- Windows keeps its identity and access list check unchanged.

### D4. One run per user and machine on Linux, and no promise of a file lock

- **Run lock.** On Linux the apply command opens `run.lock` in the private apply folder without sharing. It does this right after the tool checks and keeps it until it ends, also while it waits for an answer. A second run stops with `Another run of this command is active on this machine.` This is what protects kept plan files, because a new run deletes them first.
- **Self-check.** After taking the lock, the command tries to open the file again. If that succeeds, locking is switched off or the file system ignores it, and the command stops. This covers both without a list of settings.
- The system releases the lock when the process ends, however it ends. The file is never deleted, because deleting it would allow two locks. If a killed run leaves Terraform applying, the state lease in Azure stops the next run, as it does today for another machine.
- **Comparison before apply.** The plan is already hashed again directly before Terraform starts, for both the asked and the kept form. That stays and is now the protection on Linux. Nothing is added.
- **Checks.** They use a new folder with a random name per run, so they need no run lock. State copy, sources and backend metadata are already compared again after planning and after policy, which detects a lasting change. The plan file and the policy scripts are read once under a hold that does not bind on Linux.
- **Accepted on Linux** (owner decision, 2027-01-01): another program under the owner's own account can change a file between the last comparison and its use. That account can already change Azure directly.
- **Windows** keeps its holds and gets no run lock, so nothing there changes. Two runs are already safe: a plan deleted by a second run makes the first stop with `The plan is gone`, and a plan being applied cannot be deleted.

*Alternatives:* copying the plan to a sealed in-memory file (Linux only, needs native calls, for a risk that stays anyway through the same account); a lock file with a process number (stale after a crash). Both rejected.

### D5. Tests prove each system's own behaviour

No Windows assertion changes. Where a case depends on the system, Linux has its own real assertion and is never skipped:

| Case | Windows | Linux |
|---|---|---|
| Temporary folder of a case | `TMP` | `TMPDIR`; on both, the case first requires that new temporary folders land there, so "temporary files remain" cannot pass untested |
| Plan file changed while Terraform reads it | Write fails during export and apply | A program outside .NET changes the kept plan during the export: the comparison refuses and nothing is applied. A change after the comparison is not asserted |
| Second run | Not applicable | Refused while the first plans, asks and applies, with the kept plan unchanged; accepted after the first is killed; refused when locking is off |
| Folder open to others (apply) | Access rule for everyone | Mode `0755` on the apply folder and on a root's folder |
| Folder open to others (checks) | Inherited access rule gives `incomplete (temporary files)` | An open parent gives a clean run in a `0700` folder; the path check itself refuses an open folder, another user's folder and a file without a private folder above it |
| Linked folder | Junction | Symbolic link, also as `TMPDIR` |
| Inside the clone | Temporary folder in the clone refused (new on both) | Same |
| Copied state changed during a check | Write is blocked | Write lands and the check is incomplete |
| Temporary folder cannot be removed | File held open | Folder without write permission |
| Terraform CLI configuration | `APPDATA` | `HOME`, each of the three forms |
| Unsupported system | System variables replaced in the case | Same |

`infra/verification.md` maps every scenario of this change to its case. What stays manual: that an agent asks first, and the live runs.

### D6. Live proof before and after the merge

| Run | When | Why |
|---|---|---|
| Full owner suite on the Windows PC | Before the merge | Windows cannot be tested from the server |
| `StateStorage` on Linux | Before the merge | Needs no clean clone on `main` |
| `-PlanOnly` for both roots on Linux | Before the merge | A committed branch that contains `main` is enough. Never an apply |
| `Bootstrap`, `Grants` on Linux | After the merge | They require the checked-out commit, and so the Linux support, to be on `main` |
| `Protected`, `Package` on Linux | At the next deployment | They need a current deployment run; listed under Outstanding verification |

## Performance

No app or backend impact, no main-thread work and nothing for the release performance gate to measure. The run lock and the folder checks are a few local file operations next to Terraform runs.

## Security

| Item | Review |
|---|---|
| Assets | The owner's Azure and GitHub sign-in; state copies, plans and exports; the guarantee that only the shown plan is applied |
| Trust boundaries | Other users of the machine; other programs of the same user; the clone and its branch; Azure and GitHub over TLS, unchanged |
| Untrusted inputs | Environment variables, `PATH`, `TMPDIR`, `HOME`, existing folders and links. Validated by D2 and D3. No new network input |
| Data at rest | State, plans and exports only in owner-only folders (D3), removed as today. `errored.tfstate` is written by Terraform into the clone with the umask, so the runbook tells Linux users to keep the clone inside a home folder that others cannot open |
| Data in transit | Not applicable: no request changes |
| Authn / authz | Unchanged: the owner's `az` sign-in, tenant, subscription and owner checks. No role or approval rule changes |
| Secrets | None. Secretless access is unchanged |
| Supply chain | No new dependency, tool or action |

| Risk | Mitigation | Proof |
|---|---|---|
| A test runs the real `az` or `gh` under the owner's sign-in | D1 | Case in which a missing stand-in hits the refusal and fails the suite; resolution check in a new process |
| Another user reads or changes a plan or state copy | D3 | `private path *`, `apply dev refuses a private folder that is *` |
| A private folder is a link, or lies in the clone | D3 | `local path *`, linked and inside-the-clone cases |
| A second run deletes or replaces a plan waiting for its yes | D4 run lock | `apply dev second run *` |
| The run lock silently does nothing | D4 self-check | Case with locking switched off |
| A plan is changed after it was shown | D4 comparison | `apply dev refuses a plan file that was *`, and the change during the export by another program |
| A plan is changed after the last comparison, by the same user | Accepted on Linux, see D4 | None; stated in spec, runbook and PR |
| A Terraform CLI configuration redirects providers or credentials | D2 | `guarded shell refuses *` with the Linux paths |
| A branch for Linux weakens Windows | D4, D5 | Full suite on the Windows PC before the merge |

## Cost

No cost impact: no Azure resource, paid service or dependency.

## Risks / Trade-offs

- [A dropped SSH session ends Terraform during an apply, which can leave a lease and partial changes] → The runbook says to apply inside `tmux` or `screen`. Recovery is the existing one. Closing the console window on Windows has the same effect.
- [Windows behaviour breaks unnoticed, because it cannot be tested here] → Windows branches keep their code, and the owner runs the full suite on the PC on the final commit. A later fix to shared code needs that run again.
- [WSL or unusual file systems] → Not tested. They fail closed where modes or locks do not work.
- [The owner suite still does not run in CI] → Named follow-up. Until then a change to the owner tooling needs a local run on both systems.

## Migration Plan

One PR. The branch was made on the commit of PR #104, which has since been squash-merged with the same content, so it is rebased onto `main` first. Nothing is migrated: Linux has no kept plans, and Windows folders stay as they are. Rollback is a revert; Windows is unaffected.
