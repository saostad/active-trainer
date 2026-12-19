# Background music

Every session plays a playlist chosen by its music mood. Settings → "Display, sound & language" → "Music style" can keep each
session's own mood (the default), play the energetic tracks everywhere, or play the calm tracks everywhere.

| Mood | Used by |
| --- | --- |
| Calm | Yoga Trainer, Yoga Flow, the workout's cool-down |
| Energy | Desk & Mouse Relief, Knee Care, the workout's warm-up |
| Power | The workout's cardio and strength phases |

Desk & Mouse Relief and Knee Care keep one mood through every phase, so the song plays on when a body area changes.

## Energy and power tracks

All are released under [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) on OpenGameArt.
Licenses were checked on 2026-12-19. CC0 needs no credit, but we credit the artists anyway.

| File (`res/raw`) | Track | Artist | Mood | Source |
| --- | --- | --- | --- | --- |
| `music_funky_house.ogg` | Funky House | Of Far Different Nature | Energy | <https://opengameart.org/content/funky-house> |
| `music_cool_city.ogg` | Cool City | MintoDog | Energy | <https://opengameart.org/content/cool-city> |
| `music_slampe.ogg` | Slampe | Fupi | Energy | <https://opengameart.org/content/slampe-synthwave-house> |
| `music_tuesday_night.ogg` | On a Tuesday Night | Pro Sensory | Energy | <https://opengameart.org/content/on-a-tuesday-night> |
| `music_city_on_speed.ogg` | City on Speed | section31 | Power | <https://opengameart.org/content/city-on-speed> |
| `music_espelhar.ogg` | Espelhar | Fupi | Power | <https://opengameart.org/content/espelhar-loud-melodic-edm> |
| `music_technomania.ogg` | Technomania 101 (no tempo change) | Fupi | Power | <https://opengameart.org/content/technomania101-2000s-europop-electronic-dance-music> |
| `music_joyfully_loop.ogg` | Joyfully (loop) | MintoDog | Power | <https://opengameart.org/content/joyfully> |

Each was converted from the best source file offered (WAV or FLAC where there was one):

- leading silence trimmed;
- loudness normalised to −16 LUFS with a −2 dBTP ceiling (two-pass `loudnorm`);
- a 0.25 s fade-in and a 2 s fade-out added;
- encoded as Opus at 64 kb/s, 48 kHz stereo, in Ogg.

```sh
ffmpeg -i SRC -af "silenceremove=start_periods=1:start_threshold=-55dB,loudnorm=I=-16:TP=-2:LRA=11:<measured values>:linear=true,afade=t=in:d=0.25,afade=t=out:st=<length-2>:d=2,aresample=48000" \
  -c:a libopus -b:a 64k -map_metadata -1 music_NAME.ogg
```

## Calm tracks

`music_yoga_zen.ogg`, `music_zen_breeze.ogg`, `music_starlight_hop.ogg` and `music_dream.ogg` are the
calm loops this app has shipped from the start.

To add a track: put the Ogg file in `res/raw`, add it to `SoundFx.Music` with its mood, and list it
here with its license. Ship only CC0 or other licenses that allow redistribution in an app, and give
the attribution the license asks for.
