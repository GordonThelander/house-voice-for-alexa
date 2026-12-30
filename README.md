# House Voice for Alexa

Speak any text from a Hubitat hub on any Echo, in Alexa's own voice, using official Amazon routes only (no cookies).

**First of all: this works, provided you follow the instructions below exactly, step by step, without skipping anything.** Every step here was proven on a real hub and real Echos. Every failure I hit along the way came from a missed or mistyped step, and each one is covered in Troubleshooting.

You need to be comfortable with:
- pasting app and driver code into your hub's **Apps Code** and **Drivers Code**, and turning on OAuth for an app
- installing **Node.js** on a computer
- opening a terminal (PowerShell on Windows, Terminal on a Mac) and running one command
- signing up for a free **Amazon developer account**
- making a routine in the **Alexa app** on your phone

**This is for the developer community, not general users.** It can't be released to the general user community unless someone can package it more simply, and that is beyond my skill. If you can, please say so in the forum thread.

## What it would take to make this a public Alexa skill

The goal would be one certified skill that anyone simply enables in the Alexa app, with no developer account, script or Node.js. Getting there needs:

1. **A cloud service run for everyone.** Amazon requires a published skill to check the cryptographic signature on every request ([Amazon's requirement](https://developer.amazon.com/en-US/docs/alexa/custom-skills/host-a-custom-skill-as-a-web-service.html)), and I couldn't do that inside a Hubitat app. A small service would have to do the check, know which hub belongs to which Amazon user, and pass each request on to the right hub. Someone has to build it, host it, pay for it and keep it running for as long as people use it.
2. **Account linking**, so each user connects their own Amazon account to their own hub, plus a privacy policy and terms of use.
3. **Amazon's beta test and certification.** A beta test allows at most 500 testers and lasts at most 90 days, and it can't be extended ([Amazon's beta testing page](https://developer.amazon.com/en-US/docs/alexa/custom-skills/skills-beta-testing-for-alexa-skills.html)). Inside that window it needs testers in each country (Australia, the US, the UK, Canada and India) and on different Echo models, following a test script and reporting back. Then it goes through Amazon's certification review.
4. **Ongoing support** whenever Amazon or Hubitat change something.

**I'm willing to do it, but I'd need a lot of participants to help:** beta testers in every one of those countries, and at least one person who can help build and run the cloud service. If that's you, say so in the forum thread.

House Voice lets any rule on your hub say **any text** on **any Echo you choose**, in Alexa's own voice.
It uses only official Amazon routes: Hubitat's own Alexa skill, an Alexa routine, and a private
Alexa skill in your own free Amazon developer account. It doesn't need cookies, a server, Home
Assistant, an AWS account or a paid service.

It has been tested on four speakers in one house: two Echos, an Echo Dot and a WiiM player with Alexa
built in. Every run spoke the text about **2 seconds** after the rule ran (1.9 to 2.6 s).

---

## Why I built this

### Echo Speaks has failed, and can't be kept going

Echo Speaks drove Echos through Amazon's private Alexa web API, logging in with your captured Amazon
cookies. Amazon has never supported that API, so every Amazon change can break it:

- The cookie server relied on Heroku's free tier, which ended on 28 Nov 2022. Since then everyone has to host their own server ([thread](https://community.hubitat.com/t/echo-speaks-heroku-end-anxiety-support-group-see-one-solution-below/104378)).
- Cookie refreshes fail with "Amazon Cookie Refresh FAILED 408" until you log in again ([issue #1231](https://github.com/tonesto7/echo-speaks/issues/1231), opened 8 Aug 2026, still open).
- In October 2026 Amazon moved to a new sign-in flow, which posts to a page the Echo Speaks server's login proxy doesn't handle, and Echo Speaks' login broke. It's been kept alive only by community patches ([one](https://github.com/ndmax/echo-speaks-ax-login-patch), [another](https://github.com/mrfy8/echo-speaks-ax-patch)).
- On 21 Dec 2026 its author wrote that they have moved fully to Home Assistant, and that it may be time to rebuild Echo Speaks and its server ([release thread, post 2926](https://community.hubitat.com/t/release-echo-speaks-v4/68843/2926)). In [What's Next for Echo Speaks?](https://community.hubitat.com/t/whats-next-for-echo-speaks/166034) (Sep 2026), users call it essentially dead.

Anything built on cookies and a private API will keep breaking, whoever maintains it.

### What else I looked at (all read 30 Dec 2026)

| Option | Why it isn't this |
|---|---|
| Hubitat's own Alexa skill plus a routine with "Alexa says" | The text is fixed when you make the routine. It can't be any text from a rule. |
| [Hubitat Alexa Routine Trigger](https://community.hubitat.com/t/release-hubitat-alexa-routine-trigger/160793) | It makes routine triggers easier, but the spoken text is still fixed. |
| [Voice Monkey](https://voicemonkey.io/pricing) | It works, but it's a third-party cloud service. The free plan gives 200 requests a month and 5 speakers; paid plans start at A$10.99 a month. |
| [HA Alexa Devices Bridge](https://community.hubitat.com/t/release-ha-alexa-devices-bridge-cookie-free-alexa-tts-announcements-voice-commands-dnd-via-home-assistant/168377) (26 Dec 2026) | You need to run Home Assistant as well. Its [alexa_devices](https://www.home-assistant.io/integrations/alexa_devices) integration signs in to your Amazon account itself, and as far as I can tell uses Amazon's non-public interface. |
| [Alexa Media Player](https://github.com/alandtse/alexa_media_player) (Home Assistant) | It's cookie-based, and its own page warns that Amazon may cut off access at any time. |
| Hubitat's Bluetooth speaker support, with an Echo paired as a speaker ([2.5.2 notes](https://community.hubitat.com/t/release-2-5-2-available/166477)) | C-8 Pro only. It plays the hub's own text-to-speech over Bluetooth, not Alexa's voice. I haven't tried it. |

**Prior art, with credit:** [alexa-ha-assist-bridge](https://github.com/foXaCe/alexa-ha-assist-bridge) uses the same chain for Home Assistant (a routine opens a private skill that fetches text), aimed at asking yes/no questions. I found nothing on this forum or GitHub that does this for Hubitat. If I've missed something, please say so in the forum thread.

### Why this is the only workaround I could find that stays on official routes

Amazon offers no official way for a hub to send free text to an Echo. Three official pieces do exist,
and House Voice joins them together:

1. Hubitat's own Alexa skill can tell Alexa that a contact sensor opened.
2. An Alexa routine can react to that by opening a custom skill on a particular Echo.
3. A custom skill can ask your hub what to say, and Alexa says it.

Nothing in that chain logs in as you, stores cookies or scrapes a web page. If Amazon changes something, it will be an official, documented interface that changes.

### Why it's a private skill that every user sets up for themselves

I'd rather publish one skill that everyone just enables. Here is what stands in the way:

- **Security check.** Amazon requires a published skill to check every request's cryptographic signature ([Amazon's requirement](https://developer.amazon.com/en-US/docs/alexa/custom-skills/host-a-custom-skill-as-a-web-service.html)). I couldn't do that check inside a Hubitat app, which can't fetch and verify Amazon's certificate chain. A private development skill works without that check.
- **A server in the middle.** A published skill has one address for everyone. That means a cloud service that does the signature check, links each user's Amazon account to their own hub, and keeps running and paid for indefinitely, plus a privacy policy and Amazon's certification review.
- **Testing.** Amazon's beta test allows at most **500 testers** and runs for at most **90 days**, which can't be extended ([Amazon's beta testing page](https://developer.amazon.com/en-US/docs/alexa/custom-skills/skills-beta-testing-for-alexa-skills.html)). To pass certification, enough people in each country (AU, US, UK, CA, IN) and on different Echo models would need to install it, test it and report back inside that window.

**I'm happy to do it if people are willing to put their shoulder to the wheel:** testers in each country who'll follow a test script and report back within the 90 days, and someone willing to help build and run the small cloud service. If that's you, say so in the forum thread.

Until then, the private skill route works today, costs nothing, and takes about 20 minutes per house.

---

## How it works (30 seconds)

1. Your rule does **speak** on a House Voice speaker device, for example "Living Room Echo Speaker", with your text.
2. The device keeps the text and opens its built-in contact sensor for 10 seconds.
3. Hubitat's own **Amazon Echo Skill** app tells Alexa the contact opened.
4. An Alexa **routine** ("when Living Room Echo Speaker opens") opens **your private House Voice skill** on that Echo.
5. Alexa asks your hub for the message through Hubitat's cloud, and the Echo speaks it.

The skill lives in **development mode** in your own free Amazon developer account. It's never published, and nobody else can see or use it.

## What you need

- A Hubitat hub with the **Hubitat cloud** connection working. Check that **Settings → Hub Details** shows a cloud address.
- An **Amazon developer account** (free, https://developer.amazon.com). Sign up with the **same Amazon account your Alexa app uses**.
- A computer (Windows, Mac or Linux) with **Node.js** installed (the LTS version from https://nodejs.org). The setup script needs it once.
- The **Alexa app** on your phone, for one step that Amazon only allows there.

---

## Step 1. Put the code on your hub

House Voice isn't in Hubitat Package Manager yet, so install it by hand:

1. **Drivers Code → + New Driver**. Paste all of [`hubitat/house-voice-speaker-driver.groovy`](hubitat/house-voice-speaker-driver.groovy). Press **Save**.
2. **Apps Code → + New App**. Paste all of [`hubitat/house-voice-app.groovy`](hubitat/house-voice-app.groovy). Press **Save**.
3. On that app's code page, open the **⋮** menu (top right), choose **OAuth**, press **Enable OAuth in App**, then **Update** ([Hubitat's docs](https://docs2.hubitat.com/en/user-interface/developer/apps-code)).
   *Without this step, the app can't receive Alexa's requests.*

## Step 2. Add the app and your speakers

1. **Apps → + Add User App → House Voice**.
2. Under **Speakers**, type a name for the first Echo that should talk, for example `Living Room Echo Speaker`, and press **Add speaker**. Repeat for each Echo.
   *Tip: name each one after its Echo, ending in "Speaker". You'll pick it by this name in the Alexa app.*
3. Press **Done**, then open **House Voice** again.
4. At the top is a long address starting `https://cloud.hubitat.com/api/…`. **Copy it** and keep it private: anyone who has it can read a waiting message (though they can't control anything).

## Step 3. Create your private Alexa skill (one script, about 2 minutes)

Download this repository (**Code → Download ZIP** at the top of this page) and unzip it. Then open a terminal **in the unzipped folder**:

- **Windows:** open the folder in File Explorer, click the address bar, type `powershell` and press Enter. Then run:
  ```
  powershell -ExecutionPolicy Bypass -File .\setup\create-skill.ps1
  ```
- **Mac / Linux:** open Terminal, `cd` into the folder, and run:
  ```
  bash setup/create-skill.sh
  ```

The script walks you through five steps:
1. **Your browser opens at Amazon.** Sign in with the same Amazon account as your Alexa app and press **Allow**. Back in the terminal, when it asks whether to link an AWS account, type **n** and press Enter.
2. **Paste the address** from Step 2.4 and press Enter.
3. It creates the skill **House Voice** in your developer account.
4. It loads the skill's words for English (AU, GB, US, CA, IN) and turns on testing.
5. It prints your **Skill ID**, which starts `amzn1.ask.skill.`

At the end it removes the Amazon sign-in it saved on your computer.

**Paste the Skill ID** into the **Skill ID** box in House Voice on your hub, and press **Done**.
*Until the Skill ID is there, the hub refuses every request.*

*Tested 30 Dec 2026 on Windows, both the PowerShell script and the bash script (in Git Bash). Not yet tested on a Mac or Linux.*

> Why a script and not the developer console website? The console has many screens and they change
> often. The script uses Amazon's own command-line tool (ask-cli 2.30.7) to do the same in one go.
> npm warns about old packages inside ask-cli (7 marked high, 30 Dec 2026). That matters little for a
> tool you run once and then remove, but you should know.

**Optional check:** `tests\live-skill-test.ps1` creates a throwaway skill, sends it one test request, and deletes it again. It proves the script works on your computer and that Amazon can reach your hub.

## Step 4. Let Alexa see the speakers

1. On the hub: **Apps → + Add Built-In App → Amazon Echo Skill**, or open it if you already have it. Under **Select Contact Sensor Devices**, tick **only your "… Speaker" devices**, then press **Done**.
2. In a computer's browser, open Hubitat's Alexa skill page **on the Amazon site your Alexa account belongs to**:
   - Start at https://www.amazon.com/Hubitat-Inc/dp/B07DD58XX5. An Australian account was linked there.
   - If that page has no Enable or Disable button and says your account belongs to another Amazon site, open that site with the same ending `/dp/B07DD58XX5`.
   - Check that it's **Hubitat by Hubitat Inc.**, not the look-alike from "Hubitat Development Authority".
3. If the button says **Enable**, click it. **If it says Disable** (you linked it before), click **Disable**, then **Enable**. *Skipping this left Alexa unable to see new devices in testing.*
4. Sign in to Hubitat, choose your hub, make sure your "… Speaker" devices are ticked, and click **Authorize**. You should see **"Hubitat has been successfully linked"**. Alexa then finds the speakers by itself.

> Why the browser? The new Alexa+ app has no skill search, and asking Alexa to "enable the Hubitat skill" is refused.

## Step 5. One Alexa routine per speaker (phone only)

Amazon only lets you make routines in the **Alexa app on your phone**. The website alexa.amazon.com
has no Routines page. These screens are from the **Alexa+** app, 30 Dec 2026, with device names blurred.

1. **More → Routines → +** (top right). The screen says **New Routine**.

   ![New Routine](docs/screenshots/routine-01.jpg)
2. **WHEN: Add an event → Smart Home →** your speaker, for example `Living Room Echo Speaker`.

   ![When this happens](docs/screenshots/routine-02.jpg)
3. On **When Contact Sensor is…**, tap **Open**. **Close is selected by default, so change it.** The line underneath must then say "When … **opens**". Tap **Next**.

   ![Close is the default: tap Open](docs/screenshots/routine-03.jpg) ![The event now says opens](docs/screenshots/routine-04.jpg)
4. Scroll down to **ALEXA WILL: Add an action → Customised** (the first line).

   ![Customised is the first line](docs/screenshots/routine-05.jpg)
5. Type exactly **`open house voice`** and tap **Next**. (The text is blurred in the screenshot.)

   ![Type open house voice](docs/screenshots/routine-06.jpg)
6. Under **Hear Alexa from**, tap **+ Choose Device** and pick **the Echo itself**. Don't leave it empty.

   ![Hear Alexa from](docs/screenshots/routine-07.jpg)
7. **Save**. Your routines list now shows "… Speaker opens".

   ![Routines list](docs/screenshots/routine-08.jpg)

*Don't look for House Voice under Add action → Skills. Development skills aren't listed there, which is why the routine uses "Customised".*

## Step 6. Pair each speaker with its Echo (once each)

In **House Voice** on the hub, press **Pair Living Room Echo Speaker**, then within 5 minutes press **Speak the test line on Living Room Echo Speaker**. That Echo should say **"Paired. This is House Voice."** The page then shows "paired with Echo …" and the last 6 characters of that Echo's ID.

Pairing means each speaker device only ever talks through its own Echo, and someone who only has your address can't claim a speaker. **Unpair** undoes it.

## Step 7. Use it

In any rule, notification or dashboard, use **speak** on the speaker device with your text. You can also test it on the device's own page: **Commands → Speak**, type some text, **Run**.

![Speak command on the device page](docs/screenshots/hub-device-speak-command.png)

- **Volume** and **Voice name** on that page do nothing. Alexa always uses its own voice, at the Echo's current volume.
- Text is cut at 600 characters, and empty text is refused.
- A message is kept for 60 seconds (you can change this under Options). If Alexa doesn't fetch it in time, it's dropped rather than spoken late.
- **Music:** music playing on that Echo **pauses** while the text is spoken, then **carries on by itself** (tested once).
- Alexa speaks the text straight away, without saying "Opening House Voice" first.

---

## Troubleshooting

| What you see or hear | Cause and fix |
|---|---|
| The Echo says *"I'm not quite sure how to help you with that"* | The routine ran, but the Customised text is wrong. It must read exactly `open house voice`. In testing, a typo caused exactly this. |
| Nothing happens at all | The routine is missing, or its event is **Close** instead of **Open**. |
| The speaker isn't in the routine's Smart Home list | Step 4 isn't done, or the Alexa app hasn't refreshed yet. Go back out and in again, or say "Alexa, discover devices". If you linked Hubitat's skill long ago, do the **Disable, then Enable** in Step 4.3. |
| The Echo says *"This Echo is not paired"* | Do Step 6 for that speaker. |
| The Echo says *"Nothing to say"* | The message was older than 60 seconds, or had already been spoken. |
| The hub log says *refused a request (wrong or missing skill ID)* | The Skill ID in House Voice is missing or wrong. Paste it again from the script's output. |

## Security notes

- On every request, the hub checks the secret key in the address, that the Skill ID is yours, and that the request is less than 150 seconds old.
- It doesn't check Amazon's signature certificate, for the reason given above. That's why this stays a private development skill and is never published.
- If your address ever leaks, press **Make a new access token** in House Voice. The old address stops working at once. Then run the setup script again so the skill gets the new address.
- The hub's logs show only the last 6 characters of an Echo's ID, never the key or the message text.

## What's been tested (30 Dec 2026, one house, Alexa+)

| Speaker | Time to speak | Result |
|---|---|---|
| Echo | 2.1 s, 2.6 s | Paired, free text spoken, music paused and resumed |
| Echo | 2.2 s | Paired |
| Echo Dot | 2.2 s | Paired (after fixing a typo in the routine) |
| WiiM player with Alexa built in | 1.9 s | Paired |

Other speakers listed under **Hear Alexa from** should work but haven't been tested. Older (non-Alexa+) versions of the app may show different routine screens.

Discussion: the House Voice thread on the Hubitat community forum.
