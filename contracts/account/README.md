# GOAT account (optional)

What GoatRemote uses on thegoat.systems when the person signs in. Every call sends `X-Goat-Client: goatremote/<version> (android|ios)`. Errors are JSON `{status, message, code}`.

- Sign-in, as GoatLauncher does: `POST /api/devices/start {app: "remote", device_name}`, then `POST /api/devices/poll {device_secret}` until `status: "approved"` with a `token`. Renew with `POST /api/collections/devices/auth-refresh`. Sign out with `POST /api/devices/logout`. The token only works on `/api/remote/...`.
- Shared TVs: `GET /api/remote/settings` gives `{account, account_rev}`. `PATCH /api/remote/settings {account_merge, account_rev}` is a JSON Merge Patch. `account.tvs.<tvId>` follows [tvs.json](tvs.json), and its `sealed` follows [secrets.json](secrets.json).
- Away from home: `GET /api/remote/tvs` lists the account's TVs with GoatLauncher. `POST /api/remote/command {device, name, args}` sends a command, and `GET /api/remote/command/<id>` waits for the answer. The commands are `status`, `channels`, `play {key}`, `open_app {package}`, `sleep` and `screenshot`.

The TV side (GoatLauncher) gets the command in `remote_command` from `/api/launcher/wait`. It answers with `PUT /api/launcher/command?request=<id>`, using one of these:
- the JSON;
- a JPEG;
- an empty body with `X-Goat-Command: failed; reason=<a-z0-9_>`.

The `status` answer is `{app, label, channel?, programme?}`. The `channels` answer is the same JSON as GoatTV's `/channels` on port 6471.
