# Translating OpenSolar

OpenSolar ships with **English** (source) and **Turkish**. The app uses
standard Android resources, so adding a language needs no Kotlin changes.

## Add a language

1. Copy `android/app/src/main/res/values/strings.xml` to
   `android/app/src/main/res/values-<code>/strings.xml`, for example
   `values-de` for German or `values-ar` for Arabic.
2. Translate the values only; keep every `name` attribute unchanged.
3. Add the language to
   `android/app/src/main/res/xml/locales_config.xml`:

   ```xml
   <locale android:name="de" />
   ```

4. Run the checks:

   ```powershell
   cd android
   .\gradlew.bat lintDebug test assembleDebug
   ```

5. Open **Device → Language** and select the new language (or use Android's
   per-app language settings).

## Rules

- **No hardcoded user-facing text** in Kotlin/Compose. Use
  `stringResource(R.string.key)`.
- Keep format placeholders (`%1$s`, `%1$d`, `%%`) exactly as in the source
  string; you may reorder numbered arguments.
- Keep XML entities (`&amp;`, `\'`) valid.
- Use `<plurals>` for counts when the language needs multiple plural forms
  (for example, Slavic languages).
- Do not translate the app name `OpenSolar`.
- Date, time and number formatting are locale-aware automatically; test with
  dates such as 1 January and decimals.
- Layout must survive long translations and fonts; `FlowRow` is used for chip
  groups so labels can wrap.
- Turkish-specific note: the locale uses `%97` (percent sign first); see the
  `spo2_unit` string.

## Reviewing

- `lintDebug` reports missing or extra translations.
- The debug log screen is not translated on purpose (developer-facing).
- Add a screenshot of the translated Today/Trends screens to the pull request
  when possible.
