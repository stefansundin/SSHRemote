## Getting ready for a new release

### Check if there are strings to translate

In [strings.xml](app/src/main/res/values/strings.xml), remove `tools:ignore="MissingTranslation"` if it is present and use AI to translate the new strings to the supported languages.

Modifications to existing strings may go undetected when simply relying on `MissingTranslation`. Be sure to look at all the changes to `strings.xml` and `help.md`:

```shell
git diff v1.0.0..HEAD app/src/main/res/values/strings.xml app/src/main/res/raw/help.md
```

There is a tool called [ReorderStrings](tools/src/main/kotlin/com/stefansundin/sshremote/tools/ReorderStrings.kt) that will reformat all `strings.xml` files to adhere to the same order as the main English `strings.xml`, and remove all obsolete strings. It will also output AI prompts for the missing strings. Run the tool again when everything has been translated.

### Inspect the code

In Android Studio, open the code inspector (`Code` → `Inspect Code...`) to analyze the whole project and look for any issues worth fixing.

This will point out things like outdated Gradle, outdated libraries, and other potential issues.

### Upgrade dependencies

When upgrading an important library always review the changelog.

- https://github.com/mwiede/jsch/releases

Some dependencies may offer newer versions that are not compatible with Android 6. Some dependencies may not be restricting the `minSdk` properly, so do a final test run on Android 6 in an emulator.

## Commit before generating APK and AAB artifacts

The commit hash is automatically stored inside of these artifacts so make sure to commit before creating them.

## Create git tags

I create `versionCode/` tags whenever the `versionCode` is bumped, and then the `v1.2.3` version tag when the release is finalized.

## Release artifacts

I upload my own self-signed APK file to the GitHub release, as well as the APK signed by the Google Play Store.

The `ssh-remote-%v-release.apk` file is used by F-Droid for the reproducible build verification. https://gitlab.com/fdroid/fdroiddata/-/blob/master/metadata/com.stefansundin.sshremote.yml
