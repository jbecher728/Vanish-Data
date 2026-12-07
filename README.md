# Vanish

**F\*ck Data Brokers.**

An Android app that gets your personal data out of other people's hands, run entirely on your phone.
No server, no account, no subscription. Everything it knows about you stays on the phone.

## What it does

- **Data brokers.** Writes deletion and opt-out letters under the privacy law where you live, sends them from
  your own mailbox, reads the replies, answers excuses, chases brokers who miss the deadline, and tells you
  where to complain about the ones that refuse. Runs by itself daily or weekly.
- **Forms.** Some brokers only take a web form. Vanish opens it and gives you one-tap copies of what to enter.
  It never uploads an ID.
- **Big companies.** Google, Meta, Amazon, TikTok and others: send a deletion letter, or jump straight to
  their download-your-data and delete-account pages.
- **Free official steps.** Do-not-call lists, credit freezes, junk-mail opt-outs and more for where you live,
  as a checklist.
- **Breach alerts.** Checks your email addresses against known breaches (XposedOrNot) and checks passwords
  without sending them (Have I Been Pwned's Pwned Passwords range API: only the first 5 characters of a hash
  leave the phone).
- **Phone privacy checkup.** A guided list of settings worth changing, with buttons that open each one.

## Install

**[Download the newest Vanish APK](https://github.com/jbecher728/Vanish-Data/releases/latest/download/Vanish.apk)** (this link always gets the latest version).

Open **Releases** on your phone, download the newest `Vanish-*.apk` and open it. Allow installs from your
browser if Android asks.

## Set up

Enter your name, email, city and region, and pick where you live (that decides which law your letters quote).
To send and read mail from the phone, create an **app password** for your email account (Gmail: Google
Account → Security → 2-Step Verification → App passwords) and paste it in. It is stored encrypted on the phone
and only ever given to your own mail provider.

## How it's built

`tool/` is [fuck_data_brokers](https://github.com/gary23w/f-ck_data_brokers) (MIT), the Python engine,
shipped inside the app unchanged with [Chaquopy](https://chaquo.com/chaquopy/). `android/` is the Kotlin /
Jetpack Compose app. Every push to `main` that touches either builds a signed APK with GitHub Actions and
publishes it as a release.

A sent letter is not a deletion. "Done" means the broker said so.
