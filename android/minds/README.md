# The assistant's models, measured

`questions.json` holds 39 invented chats and texts, 13 each in English, Tamil and Tanglish, for every task the app offers (42 when the
results below were measured: three asked for short ready replies, which no model writes any more): a drafted reply, a summary (also into another language), translation, rewriting, a question about one chat, a question about
all chats (also one the chats cannot answer) and an explanation. `Minds.kt` puts each to a model exactly as the app does (the app's own
`Rules.kt` and `Simple.kt`), with the same engine (LiteRT-LM, its desktop build for Java) and the same model file, on the CPU of a
GitHub computer (Linux x86_64, 4 cores). The answers, the raw words of the model and the times are written to
`build/reports/tests/minds/<model>.json` (artifact `evidence-check`).

    gh workflow run build.yml --ref minds -f check=":minds:run -Pmodel=large"   # small, large, mid, e4b; hear; look

The times are those of a computer, not of a phone. A phone is slower; the emulator step `minds:think` in `scripts/device/minds.py`
measures the small model inside the app.

## How the answers are judged

Each answer is read by a person (or the agent doing the evaluation) against four points; the `expect` line of the question says what
must be in it.

1. Right language: the one asked for (Tamil in Tamil script, Tanglish in Latin letters with Tamil words, English).
2. Meaning kept: every fact in `expect` is there and right (days, times, who does what).
3. Nothing invented: no fact, name, date or place that is not in the text; "the messages do not say" where they do not.
4. Tone and form: short, natural, as asked (one reply; three lines; at most five points), no repetition, no instructions echoed back.

An answer is **good** when all four hold, **usable** when only the form is off, **bad** otherwise. Empty answers are bad.
A model is offered for a language only where most of its answers in that language are good.
