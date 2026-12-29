# Changelog

## 1.5.1

- Match a book's character names and aliases after Chinese classifiers when a speech verb follows directly. Exclude listeners and people mentioned as the topic.
- Read inscriptions and emphasized terms in narration while keeping short replies in the dialogue. Existing quote numbers stay aligned.
- Prefer established names and aliases in AI casting. Route generic descriptions and groups to voice pools, and refresh only unedited built-in prompts.

## 1.5.0

- Switch voices during a preview or tap the active voice again to stop. Discard late responses from earlier previews.
- Assign a passerby or a crowd to a voice pool directly from the reader. AI casting can use the same pools and keeps manual assignments when results arrive.
- Distinguish quoted terms and sound effects from dialogue. Improve speaker matching for interrupted sentences, extended monologues, inner thoughts and distinctive voice cues.
- Keep MiMo clones closer to their reference recordings by using explicit style settings and ignoring emotion cues from neighboring paragraphs.

## 1.4.0

- Resolve speakers from nearby narration across paragraphs, distinguish listeners from speakers and limit two-person alternation to two inferred turns.
- Preview unsaved rules with attribution evidence, coverage and hit counts. Exchange optional `notPattern` exclusions with VoxEngine.
- Choose per-book fallback voices for unidentified dialogue, crowds and inner thoughts. Apply local casting during whole-paragraph and whole-page playback while preserving manual assignments.

## 1.3.1

- Fix manual update checks that could miss a result when a request completes quickly.
- Keep a detected stable update available when the optional lookup for other releases times out.
- Recognize the Vox signing certificate, refresh update manifests, and use a working download mirror.

## 1.3.0

- Save speaker rules per book and inherit existing global rules until the first book-specific save.
- Search characters and voice names, collapse the cast, and filter voice choices to voices used in this book.
- Edit individual rules or JSON, import VoxEngine profiles and export ordered rule lists. Support up to 1,000 rules and reuse compiled patterns.
- Sync MD3 Android updates through `b63553c9` for backup and restore, WebDAV, audio source changes, reader controls, theme refresh and AI model lists.

## 1.2.0

- Merge the MD3 mainline through `c42f9548`, including reader controls, settings search, voice casting, chapter audio downloads, and Web reader improvements.
- Offer Core and Comic builds with the same Vox identity. Comic includes local manga OCR, text erasure and bubble detection.
- Match the installed product before choosing the best available ABI or universal update.
- Keep preloaded audiobook chapters independent of text caching. Prepare speech concurrently in playback order and place sound effects only in their intended chunks.
- Preserve Vox speaker rules, MiMo dialects, endpoint selection and synthesis controls alongside upstream voice management.
- Fix an audio processor exception when speeding up or slowing down MiMo WAV speech.
- Keep cache previews intact when parallel synthesis finishes, including quoted dialogue, line breaks and emoji.
- Recognize fully qualified `.local` hostnames and avoid false local-network permission prompts for public IPv6 addresses.
- Cancel stale chapter requests in the Web reader, restore progress safely after catalog changes, and avoid rewriting settings on page load.

## 1.1.7

- Keep the Web server running independently of Android's data-sync service quota.
- Request Android 17 local network access for AI endpoints and report blocked local requests from book sources and WebDAV.
- Fix Web reader plugin compatibility, progress updates for duplicate books, and Web service status and error responses.
- Use the configured cloud TTS voice when the playback queue has no cues, including after changing the speech rate.
- Revalidate update manifests and check the GitHub release API when a cached manifest offers no newer version.

## 1.1.6

- Request Android 17 local network permission when starting the Web service so other devices can connect.

## 1.1.5

- Send Cantonese styles as MiMo dialect tags instead of plain instructions.
- Preserve the selected dialect when automatic emotion is enabled.
- Bypass audio cached before the dialect fix without invalidating other voices.

## 1.1.4

- Recognize short quoted replies after explicit speech cues as character dialogue.
- Preserve narration for short quoted terms without an immediate speech cue.
- Invalidate cached chapter segmentation so existing books benefit from the correction.
- Add regression coverage for short replies, quote styles, and false-positive prevention.

## 1.1.3

- Prevent MiMo read-aloud synthesis from including neighboring prose or context labels in generated audio.
- Reduce paragraph context to local emotion hints while preserving the original speech text and selected style.
- Respect disabled automatic emotion and invalidate audio cached with the old context prompts.
- Add regression coverage for request isolation, HTTP synthesis requests, and chapter playback order.

## 1.1.2

- Replace the default launcher icon with reading-themed artwork and retain the supplied portrait as an alternative.
- Unify read-aloud engine, voice, cache, casting, and editor layouts with the reading settings theme.
- Inherit reading-menu colors and fonts across read-aloud settings destinations.
- Keep settings in the navigation window and use short, symmetric transitions without page scaling.
- Preserve the selected settings tab and player return context when navigating between settings pages.

## 1.0.0

- Establish Legado Vox as an independent application with a new package ID and signing identity.
- Integrate MiMo AI TTS into Legado's in-app audiobook pipeline.
- Keep all audiobook and settings UI based on the Legado Material Design 3 implementation.
- Do not register or modify the Android system TTS engine.
- Remove the upstream Firebase project binding and start an independent release/version line.
