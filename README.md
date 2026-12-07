# Devil's AI Android

Android client for https://search.devilsbookmark.com. Uses the existing web interface and a restricted native research bridge. No server or new user API key is required. The chosen AI provider still needs its existing credentials.

The initial APK is an Android **preview**, not a production-signed release. Build with JDK 17, Gradle 8.9 and Android SDK 35. GitHub Actions builds an APK and checks its signature before publishing the first preview release. Android requires the user's confirmation to install an APK from outside the Play Store.

Native research initially supports public news RSS search and selected public publisher excerpts (BBC and Indian Express), with the website's existing research Worker as fallback. The app does not control Chrome, access browser history, bypass access controls, or download private material. Public search terms go to search/feed providers; retrieved text goes to the selected model under the site's existing settings. The app's native bridge is available only to the trusted main-frame website origin.

Known preview limitation: browser-generated blob downloads and local GGUF inference inside WebView have not been validated. Cloud API chat and normal browser fallback are the intended initial use case. Future public updates require a stable private release signing key held outside the repository.
