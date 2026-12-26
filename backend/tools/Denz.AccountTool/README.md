# Account deletion: owner procedure

Who may run which command is set in the root `AGENTS.md`.

Deleting in the app removes the cloud data at once; the sign-in identity is removed by this procedure with `backend/tools/Denz.AccountTool`. Denz promises that everything is deleted within **30 days** of the request, so run it weekly. The tool works on dev only and uses the owner's own `az` sign-in in both tenants; nothing is stored. It needs the owner's `Storage Table Data Contributor` grant from `infra/bootstrap`. Agents may run `pending`; they run `complete` and `prune` only after the owner's yes in the current conversation, and no infrastructure approval covers that. `request` is owner-only: the owner runs it outside agent sessions, and an agent never runs it.

Run it from a clean clone on `main`. The sign-ins use their own Azure CLI profile, so the external-tenant administrator session stays out of the everyday one, and sign out afterwards:

```powershell
$env:AZURE_CONFIG_DIR = "$HOME\.azure-denz-deletion"
az login --tenant 0b79d738-0b74-4be7-b81d-6f8667f3bce5
az login --tenant f541e620-a16f-45ac-a1eb-a391a6bcd962 --allow-no-subscriptions
dotnet run --project backend/tools/Denz.AccountTool -- pending
dotnet run --project backend/tools/Denz.AccountTool -- complete
dotnet run --project backend/tools/Denz.AccountTool -- prune
az account clear
Remove-Item Env:AZURE_CONFIG_DIR
```

- `pending` lists the accounts whose identity is still there, oldest first. It exits `2` when a request is older than 21 days. It needs only the first sign-in.
- `complete`, when `pending` lists anything: deletes remaining cloud data, then the identity and its recycle bin entry. It stops at the first error; correct the cause and run it again. It exits `1` when a record stays pending:
  - **Refused:** the account is the signed-in operator, holds a directory role or has no local identity of the customer tenant. Nothing of it was deleted; find out how its record came to be.
  - **Recycle bin did not list the deleted user:** run `complete` again. Check Deleted users in the Entra admin center of the external tenant if it keeps happening.
  - When it reports an identity as **not found**, neither as a user nor in the recycle bin, the record is closed; check Deleted users there too.
- `prune` removes deletion records 30 days after their identity was removed.
- A device that had not reached the backend before the identity was removed stays at "Sign in again" when its session ends; it can still sign out.

A request by email to the privacy contact address:

1. Check that it came from the address it names.
2. Send a new email asking the sender to confirm the deletion by answering with a fresh random code, a new one for each request (for example `[guid]::NewGuid().ToString('N').Substring(0, 8)`). Type the address by hand and never use Reply, because a Reply-To header can send the question to someone else.
3. Only when an answer contains that code, sign in as above and run `dotnet run --project backend/tools/Denz.AccountTool -- request`, outside any agent session. A plain "yes" is not enough. The command asks for the address, then records, blocks and deletes the account. It deletes nothing when no account, or more than one, matches, or when it refuses the account.
4. Reply within the 30 days that the account is deleted, or that there is no account for the address.
5. Then delete the mail thread. Record nothing else about the person.
