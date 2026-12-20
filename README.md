# VLC: Schleeeeep edition 💤

This is just a little project I made for myself.

I fall asleep to a TV show playing on my tablet every night. After years of trying different media players, I've gotten quite specific about what I want from one.

I couldn't find a player that had everything I wanted, so I decided to whip up my own.

**Full disclaimer** — I made this project with help from AI.

![Schleeeeep edition home screen with a sunset wallpaper and the last episode highlighted in orange](docs/screenshots/home.png)

## About

This is my personal fork of [VLC for Android](https://github.com/videolan/vlc-android), based on **VLC 3.80.0 Alpha 7**. I don't plan to keep up with every new VLC release as long as this version does what I need it to do.

## Screenshots

| Automatic sleep timer | Last watched episode |
|:---:|:---:|
| [![Timer options with one hour selected](docs/screenshots/automatic-timer.png)](docs/screenshots/automatic-timer.png) | [![Episode list with an orange title and progress bar](docs/screenshots/last-watched.png)](docs/screenshots/last-watched.png) |
| **Resume earlier position** | **Wallpaper editor** |
| [![Button offering to resume at 8:35 while the episode plays](docs/screenshots/resume.png)](docs/screenshots/resume.png) | [![Wallpaper preview with zoom, fit and fill controls](docs/screenshots/wallpaper-editor.png)](docs/screenshots/wallpaper-editor.png) |

## What's different?

### 💤 Automatic sleep timer

- Pick 30 minutes, 1 hour or a custom duration. The app remembers your choice until you change it.
- The timer starts fresh whenever you choose something to play.
- Autoplay keeps the same countdown. If a 20-minute episode finishes, your one-hour timer still has 40 minutes left.
- Change the timer from Settings or the video playback screen.

### 🧡 Last watched episode

When you stop playback or the timer runs out, the episode title turns orange. An orange bar shows how far you got. Each folder and playlist remembers its own last episode.

Especially useful when you wake up the next day with absolutely no idea how many episodes you slept through.

### 🛏️ Sleep-friendly playback

- Every episode starts from the beginning. Episodes you sleep through won't get marked as watched.
- Pick the highlighted episode yourself and a **Resume earlier position** button appears for 10 seconds. The video keeps playing while you decide.
- Autoplay skips the prompt and always starts at the beginning.

That way, I can go back a few episodes the next night without having to clear any saved positions.

Sleep-friendly playback is on by default. You can turn it off under **Settings → Interface → Sleep-friendly playback**.

### 🖼️ Custom wallpapers

Choose a picture for your media library, then drag and zoom to position it in a full-screen preview. The picture fits the visible area so the header and sidebar won't cover it. You can also adjust the opacity or blur the background.

### 🎨 A little personal touch

The app shows up as **VLC: Schleeeeep edition** on Android. Inside, the header has its own little *VLsChleeeeep* logo.

## Development

I'm very much a beginner when it comes to programming, so please keep that in mind. There may be bugs, and updates will happen whenever I feel like adding something or fixing something that bothers me.

If you're interested in building it yourself, see the [original VLC for Android build instructions](README.upstream.md#build).

## Credits and license

All credit for the original VLC media player goes to the amazing people at [VideoLAN](https://www.videolan.org/) and everyone who has contributed to VLC for Android.

This is an unofficial, independently modified fork. It isn't affiliated with or endorsed by VideoLAN.

This fork retains the original licensing terms. See [COPYING](COPYING) and the [original VLC for Android README](README.upstream.md#license) for details.
