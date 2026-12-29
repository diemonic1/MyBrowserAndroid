# Stage 10 — sync: what to check by hand

Build 1.0.55 is already on the phone, sync is off. The phone has **never yet** exchanged with the real cloud or the PC: the agent checked
on a fake storage. So first the test folder `mybrowser-test`, the working folder later.

## Important: do not connect the working PC version to the test folder
The PC program keeps everything in one place (`%APPDATA%\MyBrowser`) and forgets nothing on a folder change. If you change the folder in your working program
to `mybrowser-test`, real data will go into the test one, and everything you delete or add there for a trial will spread into the working one after you go back.

Safe ways to get a "second PC" for a trial:

- **A separate Windows account — recommended.** It has its own data folder, the working program does not see it.
  Settings → Accounts → Other users → add (a Microsoft account is not required). Sign in to it and run the same
  `S:\Programs\MyPrograms\MyBrowser\MyBrowserWindows\publish\MyBrowser.exe`. Delete the account after the trial. The agent did not check running under a second account, the conclusion is from the code.
- Another computer on which MyBrowser has not been run yet.
- Without a PC at all: steps 1–2 and 5 below check the phone and the cloud, and the exchange is checked on the working folder.

## 1. Connect the phone to the test folder
Menu → Settings → the first row "Sync". Enter the same as on the PC (Settings → Sync):

| Field | What to enter |
|---|---|
| Address, Region | do not change if the PC has Cloud.ru |
| Tenant ID, Bucket, Key ID | as on the PC |
| Folder | leave `mybrowser-test` |
| Key Secret | as on the PC; if it is not visible there — from where you saved it, or a new key in Cloud.ru |
| Name | what the phone will be called on other devices |
| Sync password | **a new one, made up for the trial**, at least 8 characters |

1. "Check connection" → "Connected. There are no other devices in the cloud yet."
2. "Turn on…" → repeat the password → look at the size → "Turn on". In a few seconds a green circle and "Everything is synced".

## 2. Phone only
1. Add a bookmark, leave the browser and return → no errors in the section.
2. Turn on airplane mode, "Sync now" → "Can’t reach the storage.". Turn it off, tap again → green again.
3. If Cloud.ru answers "no rights", wait: the rights do not reach its servers at once.

## 3. Connect the second PC
In the trial account: Settings → Sync → the same data, folder **`mybrowser-test`** (on the PC another one is set by default — fix it before
"Check connection"), the same trial password. "Check connection" must name your phone. Turn on.

## 4. Exchange (wait up to two minutes in each direction, the browser on screen)

| Do | Expected |
|---|---|
| A bookmark and a folder on the PC | appeared on the phone, the same order |
| A bookmark on the phone, delete another | the same on the PC |
| Open a site on the phone | the page is in the PC history, the tab in the list of other devices' tabs |
| Search engine on the phone: Yandex | Yandex on the PC too |
| A new profile with an avatar on the PC | appeared on the phone with the avatar |
| Set a password for it on the PC | the phone asks in "Sync" to set the same password; after that the profile's bookmarks match again |
| Delete this profile on the PC | the phone asks: "Delete" or "Keep" |
| An app (site) on the PC, the appearance color | not visible on the phone, nothing lost or reset on the PC |
| Delete on the phone a folder holding more than half of all bookmarks and at least 20 | the phone asks "Delete everywhere" / "Restore"; "Restore" brings everything back |

The phone's home screen buttons and background are not synced — by design. The phone only stores the PC apps and passes them on.

## 5. Turn off
"Turn off…" → "Turn off and delete copy". The data on the phone remains. On the trial PC turn off with deleting the copy too.

## 6. Move to the working folder
When: steps 1, 2 and 4 passed without errors and extras. If there was no PC for the trial, first close MyBrowser on the working PC (through the tray icon)
and copy the `%APPDATA%\MyBrowser` folder somewhere.

1. While sync on the phone is off, delete the trial bookmarks, history and profiles on it. What remains will go to the working PC.
   Deletions from the trial are not carried to the working folder: the phone starts a new folder from a clean slate.
2. Enter the folder as on the working PC (usually `mybrowser`) and the **working** sync password.
3. "Check connection" → must name your working PC. If it does not, the folder is wrong, do not turn on.
4. "Turn on…" → the warning about the working folder → "Connect working folder" → "Turn on".
5. At once compare the bookmarks on phone and PC. The search engine on the phone becomes the same as on the PC.

## 7. Small things
- The "Sync" screen is open → in recent apps it is blank instead.
- Scroll the history while sync is running → without jerks.
