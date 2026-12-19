# Installing AmbaSU

AmbaSU is a manager app for devices already rooted with **KernelSU-Next**. It replaces the manager only — it does not root your phone by itself and does not change your kernel.

## Requirements

- A device rooted with KernelSU-Next (LKM or GKI mode), on a kernel supported by KernelSU-Next
- Android 8.0 (API 26) or newer
- The stock KernelSU-Next manager installed (recommended, so AmbaSU can install over it)

## Install

1. Download the latest `AmbaSU*.apk` from the [Releases page](https://github.com/Zacky2GD/AmbaSU/releases).
2. Open the APK and install it. It installs **over** the existing KernelSU-Next manager (same package), so your modules, superuser grants, and settings are kept. If Android asks, allow installs from your browser/files app.
3. Open AmbaSU. On first open you may see a short welcome tour.
4. Check the Home screen: it should show **Working**, with your kernel and manager versions listed. That means AmbaSU is talking to your KernelSU-Next kernel correctly.
5. Open the Superuser and Module tabs once to confirm your apps and modules are still listed.

## If root does not show after a reboot

In LKM mode the boot daemon (`ksud`) has to match the manager. If Home says **Not installed** after a reboot:

1. Install the original KernelSU-Next manager once and open it (this refreshes the boot daemon).
2. Install AmbaSU again over it.
3. Reboot and check Home shows **Working**.

AmbaSU also refreshes the bundled daemon automatically when it detects a mismatch, so this is rarely needed.

## Safe mode (rescue)

If a module ever makes the phone bootloop or misbehave:

- Hold **Volume Down** during boot. KernelSU enters safe mode and modules stay inactive for that boot.
- Open AmbaSU, disable or remove the problem module, then reboot normally.

## Rollback

- Install a previous AmbaSU release APK, or
- Install the original KernelSU-Next manager APK over AmbaSU.

Your modules and settings live outside the manager app, so switching managers does not remove them.

## Notes

- AmbaSU is a **public beta**: expect bugs. Please report them on [GitHub Issues](https://github.com/Zacky2GD/AmbaSU/issues) with your device model, kernel version, AmbaSU version, and a diagnostics log (Settings → Diagnostics) if you have one.
- Back up your modules list and important data before testing mount-mode switches or new modules.
