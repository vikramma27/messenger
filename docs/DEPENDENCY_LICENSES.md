# Dependency licences

<!-- models -->
## Models (apart from the engine)

The app contains no model. A person downloads one when they choose it, straight from Hugging Face, without an account. Each model stands under its own licence, which the list in the app names beside its size. The engine that runs them, LiteRT-LM (`com.google.ai.edge.litertlm:litertlm-android`), is a part of the app under the Apache License 2.0 and is listed below with the other parts. Gemini Nano is not downloaded by the app: on phones that have it, it belongs to Android (AICore) and is used through ML Kit (`com.google.mlkit:genai-prompt`) under the ML Kit Terms of Service.

| Model | Made by | File | Comes from | Licence of the model |
| --- | --- | --- | --- | --- |
| Qwen3 0.6B | Alibaba Cloud (Qwen team) | 0.34 GB | [litert-community/Qwen3-0.6B](https://huggingface.co/litert-community/Qwen3-0.6B) | [Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| Qwen3 1.7B | Alibaba Cloud (Qwen team) | 0.98 GB | [litert-community/Qwen3-1.7B](https://huggingface.co/litert-community/Qwen3-1.7B) | [Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| Gemma 4 E2B | Google DeepMind | 2.48 GB | [litert-community/gemma-4-E2B-it-litert-lm](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) | [Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0) |

Further models that the app finds on the site's list show their licence as the site gives it; the list keeps only those that need no account.
<!-- /models -->

<!-- generated -->
## App: parts by licence

| Licence | Parts |
| --- | --- |
| AGPL-3.0 | 2 |
| Android SDK licence | 13 |
| Apache-2.0 | 234 |
| BSD-3-Clause | 3 |
| GPL-2.0 with Classpath Exception | 1 |
| ML Kit Terms of Service | 3 |

## App: every part in the release build

| Part | Version | Licence |
| --- | --- | --- |
| androidx.activity:activity | 1.13.1 | Apache-2.0 |
| androidx.activity:activity-compose | 1.13.1 | Apache-2.0 |
| androidx.activity:activity-ktx | 1.13.1 | Apache-2.0 |
| androidx.annotation:annotation | 1.10.0 | Apache-2.0 |
| androidx.annotation:annotation-experimental | 1.5.0 | Apache-2.0 |
| androidx.annotation:annotation-jvm | 1.10.0 | Apache-2.0 |
| androidx.appcompat:appcompat | 1.7.0 | Apache-2.0 |
| androidx.appcompat:appcompat-resources | 1.7.0 | Apache-2.0 |
| androidx.arch.core:core-common | 2.2.0 | Apache-2.0 |
| androidx.arch.core:core-runtime | 2.2.0 | Apache-2.0 |
| androidx.autofill:autofill | 1.0.0 | Apache-2.0 |
| androidx.biometric:biometric | 1.4.0 | Apache-2.0 |
| androidx.camera:camera-camera2 | 1.7.0 | Apache-2.0 |
| androidx.camera:camera-camera2-pipe | 1.7.0 | Apache-2.0 |
| androidx.camera:camera-common | 1.7.0 | Apache-2.0 |
| androidx.camera:camera-core | 1.7.0 | Apache-2.0 |
| androidx.camera:camera-lifecycle | 1.7.0 | Apache-2.0 |
| androidx.camera:camera-video | 1.7.0 | Apache-2.0 |
| androidx.camera:camera-view | 1.7.0 | Apache-2.0 |
| androidx.camera.featurecombinationquery:featurecombinationquery | 1.7.0 | Apache-2.0 |
| androidx.camera.viewfinder:viewfinder-core | 1.5.1 | Apache-2.0 |
| androidx.collection:collection | 1.6.0 | Apache-2.0 |
| androidx.collection:collection-jvm | 1.6.0 | Apache-2.0 |
| androidx.collection:collection-ktx | 1.6.0 | Apache-2.0 |
| androidx.compose:compose-bom | 2026.12.00 | Apache-2.0 |
| androidx.compose.animation:animation | 1.13.1 | Apache-2.0 |
| androidx.compose.animation:animation-android | 1.13.1 | Apache-2.0 |
| androidx.compose.animation:animation-core | 1.13.1 | Apache-2.0 |
| androidx.compose.animation:animation-core-android | 1.13.1 | Apache-2.0 |
| androidx.compose.foundation:foundation | 1.13.1 | Apache-2.0 |
| androidx.compose.foundation:foundation-android | 1.13.1 | Apache-2.0 |
| androidx.compose.foundation:foundation-layout | 1.13.1 | Apache-2.0 |
| androidx.compose.foundation:foundation-layout-android | 1.13.1 | Apache-2.0 |
| androidx.compose.material:material-ripple | 1.13.1 | Apache-2.0 |
| androidx.compose.material:material-ripple-android | 1.13.1 | Apache-2.0 |
| androidx.compose.material3:material3 | 1.5.0 | Apache-2.0 |
| androidx.compose.material3:material3-android | 1.5.0 | Apache-2.0 |
| androidx.compose.material3:material3-ripple | 1.5.0 | Apache-2.0 |
| androidx.compose.material3:material3-ripple-android | 1.5.0 | Apache-2.0 |
| androidx.compose.runtime:runtime | 1.13.1 | Apache-2.0 |
| androidx.compose.runtime:runtime-android | 1.13.1 | Apache-2.0 |
| androidx.compose.runtime:runtime-annotation | 1.13.1 | Apache-2.0 |
| androidx.compose.runtime:runtime-annotation-android | 1.13.1 | Apache-2.0 |
| androidx.compose.runtime:runtime-retain | 1.13.1 | Apache-2.0 |
| androidx.compose.runtime:runtime-retain-android | 1.13.1 | Apache-2.0 |
| androidx.compose.runtime:runtime-saveable | 1.13.1 | Apache-2.0 |
| androidx.compose.runtime:runtime-saveable-android | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-android | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-geometry | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-geometry-android | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-graphics | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-graphics-android | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-text | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-text-android | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-unit | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-unit-android | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-util | 1.13.1 | Apache-2.0 |
| androidx.compose.ui:ui-util-android | 1.13.1 | Apache-2.0 |
| androidx.concurrent:concurrent-futures | 1.2.0 | Apache-2.0 |
| androidx.concurrent:concurrent-futures-ktx | 1.2.0 | Apache-2.0 |
| androidx.core:core | 1.20.0 | Apache-2.0 |
| androidx.core:core-backported-fixes | 1.0.0 | Apache-2.0 |
| androidx.core:core-ktx | 1.20.0 | Apache-2.0 |
| androidx.core:core-splashscreen | 1.2.0 | Apache-2.0 |
| androidx.core:core-telecom | 1.1.0 | Apache-2.0 |
| androidx.core:core-viewtree | 1.0.0 | Apache-2.0 |
| androidx.cursoradapter:cursoradapter | 1.0.0 | Apache-2.0 |
| androidx.customview:customview | 1.0.0 | Apache-2.0 |
| androidx.customview:customview-poolingcontainer | 1.0.0 | Apache-2.0 |
| androidx.datastore:datastore | 1.1.7 | Apache-2.0 |
| androidx.datastore:datastore-android | 1.1.7 | Apache-2.0 |
| androidx.datastore:datastore-core | 1.1.7 | Apache-2.0 |
| androidx.datastore:datastore-core-android | 1.1.7 | Apache-2.0 |
| androidx.datastore:datastore-core-okio | 1.1.7 | Apache-2.0 |
| androidx.datastore:datastore-core-okio-jvm | 1.1.7 | Apache-2.0 |
| androidx.datastore:datastore-preferences | 1.1.7 | Apache-2.0 |
| androidx.datastore:datastore-preferences-android | 1.1.7 | Apache-2.0 |
| androidx.datastore:datastore-preferences-core | 1.1.7 | Apache-2.0 |
| androidx.datastore:datastore-preferences-core-android | 1.1.7 | Apache-2.0 |
| androidx.datastore:datastore-preferences-external-protobuf | 1.1.7 | BSD-3-Clause |
| androidx.datastore:datastore-preferences-proto | 1.1.7 | Apache-2.0 |
| androidx.documentfile:documentfile | 1.0.0 | Apache-2.0 |
| androidx.drawerlayout:drawerlayout | 1.0.0 | Apache-2.0 |
| androidx.emoji2:emoji2 | 1.7.0 | Apache-2.0 |
| androidx.emoji2:emoji2-emojipicker | 1.7.0 | Apache-2.0 |
| androidx.emoji2:emoji2-views-helper | 1.7.0 | Apache-2.0 |
| androidx.exifinterface:exifinterface | 1.4.2 | Apache-2.0 |
| androidx.fragment:fragment | 1.6.2 | Apache-2.0 |
| androidx.graphics:graphics-path | 1.1.0 | Apache-2.0 |
| androidx.graphics:graphics-shapes | 1.0.1 | Apache-2.0 |
| androidx.graphics:graphics-shapes-android | 1.0.1 | Apache-2.0 |
| androidx.interpolator:interpolator | 1.0.0 | Apache-2.0 |
| androidx.legacy:legacy-support-core-utils | 1.0.0 | Apache-2.0 |
| androidx.lifecycle:lifecycle-common | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-common-java8 | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-common-jvm | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-livedata | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-livedata-core | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-livedata-core-ktx | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-livedata-ktx | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-process | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-android | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-compose | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-compose-android | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-ktx | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-ktx-android | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-service | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-android | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-compose | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-compose-android | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-ktx | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-navigation3 | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-navigation3-android | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-savedstate | 2.11.1 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-savedstate-android | 2.11.1 | Apache-2.0 |
| androidx.loader:loader | 1.0.0 | Apache-2.0 |
| androidx.localbroadcastmanager:localbroadcastmanager | 1.0.0 | Apache-2.0 |
| androidx.media3:media3-common | 1.11.2 | Apache-2.0 |
| androidx.media3:media3-container | 1.11.2 | Apache-2.0 |
| androidx.media3:media3-database | 1.11.2 | Apache-2.0 |
| androidx.media3:media3-datasource | 1.11.2 | Apache-2.0 |
| androidx.media3:media3-decoder | 1.11.2 | Apache-2.0 |
| androidx.media3:media3-effect | 1.11.2 | Apache-2.0 |
| androidx.media3:media3-exoplayer | 1.11.2 | Apache-2.0 |
| androidx.media3:media3-extractor | 1.11.2 | Apache-2.0 |
| androidx.media3:media3-muxer | 1.11.2 | Apache-2.0 |
| androidx.media3:media3-transformer | 1.11.2 | Apache-2.0 |
| androidx.navigation3:navigation3-runtime | 1.2.2 | Apache-2.0 |
| androidx.navigation3:navigation3-runtime-android | 1.2.2 | Apache-2.0 |
| androidx.navigation3:navigation3-ui | 1.2.2 | Apache-2.0 |
| androidx.navigation3:navigation3-ui-android | 1.2.2 | Apache-2.0 |
| androidx.navigationevent:navigationevent | 1.1.1 | Apache-2.0 |
| androidx.navigationevent:navigationevent-android | 1.1.1 | Apache-2.0 |
| androidx.navigationevent:navigationevent-compose | 1.1.1 | Apache-2.0 |
| androidx.navigationevent:navigationevent-compose-android | 1.1.1 | Apache-2.0 |
| androidx.paging:paging-common | 3.5.3 | Apache-2.0 |
| androidx.paging:paging-common-android | 3.5.3 | Apache-2.0 |
| androidx.paging:paging-common-ktx | 3.5.3 | Apache-2.0 |
| androidx.paging:paging-compose | 3.5.3 | Apache-2.0 |
| androidx.paging:paging-compose-android | 3.5.3 | Apache-2.0 |
| androidx.paging:paging-runtime | 3.5.3 | Apache-2.0 |
| androidx.paging:paging-runtime-ktx | 3.5.3 | Apache-2.0 |
| androidx.print:print | 1.0.0 | Apache-2.0 |
| androidx.profileinstaller:profileinstaller | 1.4.0 | Apache-2.0 |
| androidx.recyclerview:recyclerview | 1.2.1 | Apache-2.0 |
| androidx.resourceinspection:resourceinspection-annotation | 1.0.1 | Apache-2.0 |
| androidx.room:room-common | 2.8.5 | Apache-2.0 |
| androidx.room:room-common-jvm | 2.8.5 | Apache-2.0 |
| androidx.room:room-ktx | 2.8.5 | Apache-2.0 |
| androidx.room:room-paging | 2.8.5 | Apache-2.0 |
| androidx.room:room-paging-android | 2.8.5 | Apache-2.0 |
| androidx.room:room-runtime | 2.8.5 | Apache-2.0 |
| androidx.room:room-runtime-android | 2.8.5 | Apache-2.0 |
| androidx.savedstate:savedstate | 1.5.0 | Apache-2.0 |
| androidx.savedstate:savedstate-android | 1.5.0 | Apache-2.0 |
| androidx.savedstate:savedstate-compose | 1.5.0 | Apache-2.0 |
| androidx.savedstate:savedstate-compose-android | 1.5.0 | Apache-2.0 |
| androidx.savedstate:savedstate-ktx | 1.5.0 | Apache-2.0 |
| androidx.sqlite:sqlite | 2.7.1 | Apache-2.0 |
| androidx.sqlite:sqlite-android | 2.7.1 | Apache-2.0 |
| androidx.sqlite:sqlite-framework | 2.7.1 | Apache-2.0 |
| androidx.sqlite:sqlite-framework-android | 2.7.1 | Apache-2.0 |
| androidx.sqlite:sqlite-ktx | 2.7.1 | Apache-2.0 |
| androidx.startup:startup-runtime | 1.2.0 | Apache-2.0 |
| androidx.tracing:tracing | 1.3.0 | Apache-2.0 |
| androidx.tracing:tracing-android | 1.3.0 | Apache-2.0 |
| androidx.tracing:tracing-ktx | 1.3.0 | Apache-2.0 |
| androidx.vectordrawable:vectordrawable | 1.1.0 | Apache-2.0 |
| androidx.vectordrawable:vectordrawable-animated | 1.1.0 | Apache-2.0 |
| androidx.versionedparcelable:versionedparcelable | 1.1.1 | Apache-2.0 |
| androidx.viewpager:viewpager | 1.0.0 | Apache-2.0 |
| androidx.window:window | 1.5.0 | Apache-2.0 |
| androidx.window:window-core | 1.5.0 | Apache-2.0 |
| androidx.window:window-core-android | 1.5.0 | Apache-2.0 |
| androidx.work:work-runtime | 2.12.0 | Apache-2.0 |
| androidx.work:work-runtime-ktx | 2.12.0 | Apache-2.0 |
| com.airbnb.android:lottie | 6.7.1 | Apache-2.0 |
| com.android.tools:desugar_jdk_libs | 2.1.5 | GPL-2.0 with Classpath Exception |
| com.google.ai.edge.litert:litert-api | 2.5.0 | Apache-2.0 |
| com.google.ai.edge.litert:litert-gpu | 2.5.0 | Apache-2.0 |
| com.google.ai.edge.litert:litert-ynnpack | 2.5.0 | Apache-2.0 |
| com.google.ai.edge.litertlm:litertlm-android | 0.21.0 | Apache-2.0 |
| com.google.android.datatransport:transport-api | 5.0.0 | Apache-2.0 |
| com.google.android.datatransport:transport-backend-cct | 5.0.0 | Apache-2.0 |
| com.google.android.datatransport:transport-runtime | 5.0.0 | Apache-2.0 |
| com.google.android.gms:play-services-auth | 22.0.0 | Android SDK licence |
| com.google.android.gms:play-services-auth-api-phone | 18.0.2 | Android SDK licence |
| com.google.android.gms:play-services-auth-base | 18.0.10 | Android SDK licence |
| com.google.android.gms:play-services-base | 18.9.0 | Android SDK licence |
| com.google.android.gms:play-services-basement | 18.10.0 | Android SDK licence |
| com.google.android.gms:play-services-cloud-messaging | 17.4.0 | Android SDK licence |
| com.google.android.gms:play-services-fido | 20.0.1 | Android SDK licence |
| com.google.android.gms:play-services-fitness | 21.3.0 | Android SDK licence |
| com.google.android.gms:play-services-stats | 17.0.2 | Android SDK licence |
| com.google.android.gms:play-services-tasks | 18.4.1 | Android SDK licence |
| com.google.auto.value:auto-value-annotations | 1.6.3 | Apache-2.0 |
| com.google.code.findbugs:jsr305 | 3.0.2 | Apache-2.0 |
| com.google.code.gson:gson | 2.14.0 | Apache-2.0 |
| com.google.crypto.tink:tink-android | 1.24.0 | Apache-2.0 |
| com.google.dagger:dagger | 2.59 | Apache-2.0 |
| com.google.errorprone:error_prone_annotations | 2.50.0 | Apache-2.0 |
| com.google.firebase:firebase-annotations | 18.0.0 | Apache-2.0 |
| com.google.firebase:firebase-common | 23.0.0 | Apache-2.0 |
| com.google.firebase:firebase-components | 20.0.0 | Apache-2.0 |
| com.google.firebase:firebase-datatransport | 21.0.0 | Apache-2.0 |
| com.google.firebase:firebase-encoders | 18.0.0 | Apache-2.0 |
| com.google.firebase:firebase-encoders-json | 19.0.0 | Apache-2.0 |
| com.google.firebase:firebase-encoders-proto | 17.0.0 | Apache-2.0 |
| com.google.firebase:firebase-iid-interop | 17.1.0 | Android SDK licence |
| com.google.firebase:firebase-installations | 20.0.0 | Apache-2.0 |
| com.google.firebase:firebase-installations-interop | 18.0.0 | Apache-2.0 |
| com.google.firebase:firebase-measurement-connector | 19.0.0 | Android SDK licence |
| com.google.firebase:firebase-messaging | 26.0.3 | Apache-2.0 |
| com.google.guava:failureaccess | 1.0.3 | Apache-2.0 |
| com.google.guava:guava | 33.7.2-android | Apache-2.0 |
| com.google.guava:listenablefuture | 9999.0-empty-to-avoid-conflict-with-guava | Apache-2.0 |
| com.google.j2objc:j2objc-annotations | 3.1 | Apache-2.0 |
| com.google.mlkit:common | 18.11.1 | ML Kit Terms of Service |
| com.google.mlkit:genai-common | 1.0.0 | ML Kit Terms of Service |
| com.google.mlkit:genai-prompt | 1.0.0 | ML Kit Terms of Service |
| com.google.mlkit:genai-schema | 1.0.0 | Android SDK licence |
| com.google.zxing:core | 3.6.0 | Apache-2.0 |
| com.squareup.okhttp3:okhttp | 5.5.1 | Apache-2.0 |
| com.squareup.okhttp3:okhttp-android | 5.5.1 | Apache-2.0 |
| com.squareup.okio:okio | 3.18.1 | Apache-2.0 |
| com.squareup.okio:okio-jvm | 3.18.1 | Apache-2.0 |
| io.github.webrtc-sdk:android | 150.7871.10 | BSD-3-Clause |
| jakarta.inject:jakarta.inject-api | 2.0.1 | Apache-2.0 |
| javax.inject:javax.inject | 1 | Apache-2.0 |
| net.zetetic:sqlcipher-android | 4.22.0 | BSD-3-Clause |
| org.jetbrains:annotations | 23.0.0 | Apache-2.0 |
| org.jetbrains.kotlin:kotlin-android-extensions-runtime | 1.9.22 | Apache-2.0 |
| org.jetbrains.kotlin:kotlin-parcelize-runtime | 1.9.22 | Apache-2.0 |
| org.jetbrains.kotlin:kotlin-reflect | 2.4.0 | Apache-2.0 |
| org.jetbrains.kotlin:kotlin-stdlib | 2.5.0 | Apache-2.0 |
| org.jetbrains.kotlin:kotlin-stdlib-jdk7 | 2.1.21 | Apache-2.0 |
| org.jetbrains.kotlin:kotlin-stdlib-jdk8 | 2.1.21 | Apache-2.0 |
| org.jetbrains.kotlinx:atomicfu | 0.28.0 | Apache-2.0 |
| org.jetbrains.kotlinx:atomicfu-jvm | 0.28.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-android | 1.11.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-bom | 1.11.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-core | 1.11.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm | 1.11.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-guava | 1.11.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-play-services | 1.11.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-serialization-bom | 1.13.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-serialization-core | 1.13.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-serialization-core-jvm | 1.13.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-serialization-json | 1.13.0 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-serialization-json-jvm | 1.13.0 | Apache-2.0 |
| org.jspecify:jspecify | 1.0.1 | Apache-2.0 |
| org.signal:libsignal-android | 0.110.0 | AGPL-3.0 |
| org.signal:libsignal-client | 0.110.0 | AGPL-3.0 |

## Pictures of others

| Set | Where | Licence | Changed |
| --- | --- | --- | --- |
| Fluent Emoji, (c) Microsoft Corporation ([source](https://github.com/microsoft/fluentui-emoji)), 68 pictures | in the app, `assets/stickers/fluent` | MIT ([text](https://github.com/microsoft/fluentui-emoji/blob/main/LICENSE)) | smaller, as WebP |
| Animated Noto Emoji, (c) Google ([source](https://googlefonts.github.io/noto-emoji-animation)), 877 pictures | 109 in the app, `assets/stickers/noto`; the others as packs in `stickers/` of the website, when a person loads one | CC BY 4.0 ([text](https://creativecommons.org/licenses/by/4.0/)) | numbers rounded, names and formulas taken out; sent as a small WebP |
| Open Peeps by Pablo Stanley ([source](https://www.openpeeps.com)), the people of 96 stickers | in the app, `assets/stickers/f-*.txt` | CC0 1.0 ([text](https://creativecommons.org/publicdomain/zero/1.0/)); the outlines were read from react-peeps, (c) 2020-present Emre Çakır, MIT | put together anew, coloured, moving, with a white edge and words of our own |
| Open Doodles by Pablo Stanley ([source](https://www.opendoodles.com)), 32 stickers | in the app, `assets/stickers/f-go.txt`, `f-rest.txt` | CC0 1.0 ([text](https://creativecommons.org/publicdomain/zero/1.0/)) | colours, movement, a white edge and words of our own |

They are made by `free.py`, `moving.py` and `folk_make.py` in `scripts/stickers`. All licences allow commercial use and changes; the notices stand on the page "Licences" of the app. All other stickers are our own (`scripts/stickers`).

## The atlas of history

Coasts, lakes and rivers (`assets/atlas/land.bin`): Natural Earth ([source](https://www.naturalearthdata.com)), public domain, made simpler and smaller by `scripts/atlas/land.py`. Realms, ways of trade and the texts of the cards are our own; each card names the two works its facts were looked up in, and `scripts/checks/atlas_cards.py` checks the files.

## Service

The program on Cloudflare has no outside parts of its own; the packages in `cloud/package.json` are for building and testing only. The words of Hushword (`cloud/src/games/wordlist.ts`, and the counts behind them in `scripts/words/counts.tsv`) are made from free lists, as [WORDS.md](WORDS.md) tells:

| List | What it gives | Licence | Address |
|---|---|---|---|
| SCOWL 2020.12.07 (Kevin Atkinson) | the dictionary, spellings, names | its own, free for every use with the notice: `docs/licences/SCOWL.txt` | http://wordlist.aspell.net |
| Tatoeba, English sentences, 26 December 2026 (the contributors of tatoeba.org) | how often a word is used in everyday sentences; no sentence is kept | CC BY 2.0 FR | https://tatoeba.org/en/downloads |
| gwordlist (hackerb9), from the Google Books Ngram Corpus | how often a word is printed | CC BY 3.0 | https://github.com/hackerb9/gwordlist |
| google-books-ngram-frequency (orgtre), from the same corpus, novels | the 10,000 words most used in novels | CC BY 3.0, the licence of the corpus | https://github.com/orgtre/google-books-ngram-frequency |
| The CEFR-J Wordlist Version 1.5, compiled by Yukio Tono, Tokyo University of Foreign Studies | at which level learners meet a word | free for research and commercial use when it is named | https://github.com/openlanguageprofiles/olp-en-cefrj |
| CMU Pronouncing Dictionary (Carnegie Mellon University) | which words rhyme | BSD-2-Clause: `docs/licences/CMUDICT.txt` | https://github.com/cmusphinx/cmudict |
| List of Dirty, Naughty, Obscene, and Otherwise Bad Words (LDNOOBW) | what is refused | CC BY 4.0 | https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words |
| cuss (Titus Wormer) | what is refused | MIT: `docs/licences/CUSS.txt` | https://github.com/words/cuss |
