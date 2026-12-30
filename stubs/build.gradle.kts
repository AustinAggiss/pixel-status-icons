// Compile-only declarations of hidden framework classes. Never packaged: the real ones are on the phone.
plugins { `java-library` }

java { toolchain { languageVersion = JavaLanguageVersion.of(17) } }
