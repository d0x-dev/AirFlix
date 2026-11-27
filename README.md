<p align="center">
  <img src="https://raw.githubusercontent.com/d0x-dev/AirFlix/refs/heads/main/uploads/nonbg.png" width="250" alt="AirFlix Logo" />
</p>

<h1 align="center">AirFlix</h1>

<div align="center">

<img src="https://raw.githubusercontent.com/d0x-dev/AirFlix/refs/heads/main/uploads/preview1.png" alt="AirFlix Preview 1" width="100%"/>
<br>


### 🚀 Advanced Ad-Free Media Streaming Experience

**An open-source Android application natively built for performance and immersive media playback.**

[![Latest Release](https://img.shields.io/github/v/release/d0x-dev/AirFlix?style=for-the-badge&logo=github&color=0D1117&labelColor=161B22)](https://github.com/d0x-dev/AirFlix/releases)
[![License](https://img.shields.io/github/license/d0x-dev/AirFlix?style=for-the-badge&logo=gnu&color=2B3137&labelColor=161B22)](https://github.com/d0x-dev/AirFlix/blob/main/LICENSE)
[![Android](https://img.shields.io/badge/Platform-Android%206.0+-3DDC84.svg?style=for-the-badge&logo=android&logoColor=white&labelColor=161B22)](https://www.android.com)
[![GitHub Stars](https://img.shields.io/github/stars/d0x-dev/AirFlix?style=for-the-badge&logo=github&labelColor=161B22)](https://github.com/d0x-dev/AirFlix/stargazers)
[![GitHub Forks](https://img.shields.io/github/forks/d0x-dev/AirFlix?style=for-the-badge&logo=github&labelColor=161B22)](https://github.com/d0x-dev/AirFlix/network)
[![Discord](https://img.shields.io/badge/Discord-Join_Discord-6567a5?style=for-the-badge&logo=discord&logoColor=white)](https://discord.gg/cr42m6maWy)

</div>

---

## ✨ Features

- 🎬 **Stream and Download Ad-Free** - Enjoy media uninterrupted.
- 🔊 **Multi Audio & External Subs Support** - Customize your playback experience.
- 📜 **WatchList** - Keep track of your favorite movies and shows.
- 🛠️ **External Player & Downloader Support** - Flexibility to use your preferred tools.
- 💻 **Sync with Desktop App** - Seamlessly handoff between mobile and desktop.
- 🧩 **Create Custom Sources** - Build and integrate your own media providers.

---

<img src="https://raw.githubusercontent.com/d0x-dev/AirFlix/refs/heads/main/uploads/preview2.png" alt="AirFlix Preview 2" width="100%"/>

## 🌐 Get Started

| Link | Purpose |
|------|---------|
| 🌍 [Official Website](https://airflix.isbest.org) | Learn more about AirFlix |
| 📥 [Download APK](https://github.com/d0x-dev/AirFlix/releases/latest) | Get the latest version |
| 💻 [AirFlix Desktop](https://github.com/d0x-dev/AirFlix-Desktop) | Get the desktop application |
| 📚 [Provider Guide](https://airflix.isbest.org/guide/adding-providers) | Add or create provider sources |

---

## 👥 Meet the Talented Team

<a href="https://gravatar.com/kittywinged08204a8ab0.card">
  <img src="YOUR_CARD_IMAGE_URL" width="400">
</a>

### 💻 Lead Developer & Founder

- <img src="https://avatars.githubusercontent.com/u/218248866?s=400&u=7d12b7d4c3f4cbb804fd5080d26623e7c94f6821&v=4" width="60" style="border-radius: 50%; margin-top: 10px;"/>
**Darkboy** - Full-Stack Android Developer
- 🔗 [GitHub](https://github.com/d0x-dev)
- 🌐 [Website](https://darkboy.pro)
- 📱 [Telegram](https://t.me/songpy)
- 📸 [Instagram](https://instagram.com/dark__336)

### 🎨 UI/UX Specialist & Designer

- <img src="https://avatars.githubusercontent.com/u/241423835" width="60" style="border-radius: 50%; margin-top: 10px;"/>
**Venom** - Creative Design Visionary
- 🔗 [GitHub](https://github.com/drkvenom786)
- 🌐 [Website](http://venomx.pro)
- 🎨 [Portfolio](https://drkvenom786.github.io/webpage/)

---

## 🛠️ Build from Source

Use JDK 17 and Android SDK 35. From the repository root, build the Kotlin debug APK with the Gradle wrapper.

```bash
./gradlew :app:assembleDebug
```

On Windows, run `gradlew.bat :app:assembleDebug`. The APK is written to `app/build/outputs/apk/debug/`.

To regenerate the bundled provider runtime after editing its TypeScript sources, run these commands from the repository root.

```bash
npm --prefix scripts ci
npm --prefix scripts run build:sandbox
npm --prefix scripts run build:kotlin-runtime
```

---

## 🏗️ Stack

The Android app uses Kotlin, Jetpack Compose, and Media3. The TypeScript provider sandbox is bundled into the APK as a WebView asset.

---

> [!IMPORTANT]
> **Disclaimer:** AirFlix App does not host, store, or provide any media content. It is not affiliated with or connected to any external providers or extensions. All content accessed through the app is managed and sourced directly by the user via third-party tools or integrations. The developers of AirFlix have no control over this content.

## 🤝 Contributing

We'd love your contributions! Here's how to help:

1. **Fork** the repository
2. **Create** a feature branch (`git checkout -b feature/amazing-feature`)
3. **Commit** your changes (`git commit -m 'Add amazing feature'`)
4. **Push** to the branch (`git push origin feature/amazing-feature`)
5. **Open** a Pull Request

---

## 💬 Support & Community

- 📧 Have questions? Open an [Issue](https://github.com/d0x-dev/AirFlix/issues)
- 🐛 Found a bug? Report it [here](https://github.com/d0x-dev/AirFlix/issues/new)

---

<div align="center">

### Made with ❤️ by the AirFlix Team

⭐ If you love AirFlix, please consider giving us a star on GitHub! ⭐

<a href="https://www.star-history.com/?repos=d0x-dev%2FAirFlix&type=date&legend=top-left">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=d0x-dev/AirFlix&type=date&theme=dark&legend=top-left" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/chart?repos=d0x-dev/AirFlix&type=date&legend=top-left" />
    <img alt="Star History Chart" src="https://api.star-history.com/chart?repos=d0x-dev/AirFlix&type=date&legend=top-left" width="500"/>
  </picture>
</a>

[⬆ Back to Top](#-airflix-)

</div>
