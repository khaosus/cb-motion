# Changelog

## 0.1.0 (first release)

- Whole-body motion for players: elbows, knees and waist bend; walk, sprint, sneak, jump and landing motion.
- Skin layers, held items, armor and capes follow the bent body.
- First-person arm unchanged.
- Emotecraft / Player Animator support: CBMotion yields while an emote plays and blends back afterwards; emote elbow,
  knee and torso bends show on CBMotion's joints.
- Emotes from resource packs (`assets/<namespace>/cbmotion/emotes/<id>.json`, Emotecraft format, loaded when first
  played), started by the scoreboard team `cb_emote_<id>`, with bends; ships with one emote, Wave. An Emotecraft emote
  takes priority while it plays.
- Client config `cbmotion-client.toml` (`motion` and `emotes` on/off).
