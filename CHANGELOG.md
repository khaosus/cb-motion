# Changelog

## 0.2.0 (first release!)

first release lets go

- players have elbows and knees now. and a waist. they bend. walking, sprinting, sneaking, jumping, landing all look way less like a cardboard box
- armor, held items, capes and skin layers bend along with you (mod armor drawn with its own renderer doesn't yet, its on the list)
- eyes!! they look around and blink. works off your skin's face, if it cant find your eyes it just leaves your face alone
- no eyes if you're invisible, spectating, or wearing a pumpkin. they close when you sleep or get hit
- if your skin already blinks with ETF we leave it to ETF
- emotecraft emotes actually bend now
- resource pack emotes work too (emotecraft format, `assets/<namespace>/cbmotion/emotes/<id>.json`, start one with team `cb_emote_<id>`). comes with a wave
- first person is untouched
- shouldn't cost you much fps, eyes don't add any draw calls
- config is `config/cbmotion-client.toml` if you want to turn stuff off

client only, 1.21.1, neoforge 21.1.249+
