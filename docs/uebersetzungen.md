# Übersetzungen

Thrym gibt es auf Englisch (Standard und Fallback), Deutsch, Französisch, Spanisch, Portugiesisch (Brasilien), Russisch, vereinfachtem Chinesisch und Japanisch. Diese Seite sammelt, was beim Übersetzen gilt: Regeln für PRs, Sprachcodes, Pluralformen, Tonfall und das Glossar der Trainingsbegriffe. Wo die Texte liegen und wie sie geprüft werden, steht in [`architektur.md`](architektur.md#lokalisierung).

## Regel für PRs

Jede Textänderung kommt im **selben PR in allen acht Sprachen**. Englisch und Deutsch sind die Ausgangstexte und werden sorgfältig formuliert. Die übrigen sechs Sprachen dürfen maschinell übersetzt werden, folgen aber dem Glossar unten. Lint (`MissingTranslation`) und `.github/scripts/check-translations.py` brechen ab, wenn eine Sprache oder eine Pluralform fehlt oder ein Platzhalter nicht passt; auf iOS gilt das nur für Schlüssel, die schon im Katalog stehen.

Wer nur Englisch und Deutsch schreiben kann, darf die übrigen Sprachen in einem PR vorläufig mit dem englischen Text füllen und das im PR sagen. Vor dem Merge kommen die Übersetzungen dazu.

## Stand der Übersetzungen

Französisch, Spanisch, Portugiesisch, Russisch, Chinesisch und Japanisch sind maschinell übersetzt (Dezember 2026) und noch nicht von Muttersprachlern geprüft. Rückmeldungen von Beta-Testern kommen als Issue. Wer eine Sprache prüft, korrigiert direkt in den Ressourcen und hält sich ans Glossar; ein Begriff, der sich ändert, wird überall und im Glossar geändert.

## Sprachcodes

| Sprache | Android `res/` | iOS-Katalog | Android `localeConfig` | F-Droid/Play | App Store |
|---|---|---|---|---|---|
| Englisch | `values/` | `en` | `en` | `en-US` | `en-US` |
| Deutsch | `values-de/` | `de` | `de` | `de-DE` | `de-DE` |
| Französisch | `values-fr/` | `fr` | `fr` | `fr-FR` | `fr-FR` |
| Spanisch | `values-es/` | `es` | `es` | `es-ES` | `es-ES` |
| Portugiesisch (Brasilien) | `values-pt/` | `pt` | `pt` | `pt-BR` | `pt-BR` |
| Russisch | `values-ru/` | `ru` | `ru` | `ru-RU` | `ru` |
| Chinesisch (vereinfacht) | `values-b+zh+Hans/` | `zh-Hans` | `zh-Hans` | `zh-CN` | `zh-Hans` |
| Japanisch | `values-ja/` | `ja` | `ja` | `ja-JP` | `ja` |

Die Spalten F-Droid/Play und App Store sind die Ordnernamen unter `fastlane/metadata/android/` bzw. `fastlane/metadata/ios/`; App Store Connect nennt Russisch, Chinesisch und Japanisch ohne Region. Portugiesisch steht ohne Region in `values-pt/` bzw. `pt`, damit auch Geräte in Portugal die Übersetzung bekommen; der Text ist brasilianisches Portugiesisch. Traditionelles Chinesisch (Taiwan, Hongkong) fällt auf Englisch zurück. `ui_language_tag` in `core/designsystem/src/main/res/values*/strings.xml` ist in jeder Sprache deren Code (`fr`, `es`, `pt`, `ru`, `zh`, `ja`); daraus bildet Android das Locale für Datumsnamen.

## Pluralformen

Die Kategorien folgen CLDR. `check-translations.py` verlangt pro Sprache genau diese:

| Sprache | Kategorien | Beispiel |
|---|---|---|
| Englisch, Deutsch | `one`, `other` | 1 Satz, 2 Sätze |
| Französisch, Spanisch, Portugiesisch | `one`, `many`, `other` | `many` gilt nur für sehr große runde Zahlen (1 000 000) und hat denselben Text wie `other` |
| Russisch | `one`, `few`, `many`, `other` | 1 подход, 3 подхода, 5 подходов; `other` (Brüche) wie `few` |
| Chinesisch, Japanisch | nur `other` | 3 组, 3 セット |

Französisch und Portugiesisch zählen 0 zu `one` („0 série“), Spanisch nicht. Russische Substitutionen auf iOS (`%#@name@`) stehen oft in einem anderen Fall als der Grundtext; dann bekommt der Eintrag eine eigene Variante statt der gemeinsamen.

## Tonfall

- Wie im Deutschen per Du: `tu` (fr), `tú` (es), `você` (pt), `ты` (ru). Japanisch höflich mit です/ます, Chinesisch neutral mit 你.
- Kurz und sachlich, keine Ausrufezeichen, keine Schuldgefühle („Du hast dein Training verpasst“ gibt es nicht).
- Französisch mit typografischem Apostroph (’) und Leerzeichen vor `:` `;` `?` `!`, Anführungszeichen « ». Spanisch mit ¿ ¡ und « ». Russisch mit « » und Gedankenstrich. Chinesisch und Japanisch mit vollbreiten Satzzeichen (，。：（）) und einem Leerzeichen zwischen Zahl und Wort nur dort, wo es dem Platzhalter folgt.
- Prozentzeichen nur, wo der englische Text eines hat. Sonst das Wort ausschreiben („pour cent“, „por ciento“, „процентов“, „百分之…“, „パーセント“): Ein loses `%` in einem Formatstring stört `String.format` und `String(format:)`.

## Glossar

| Deutsch | Englisch | Französisch | Spanisch | Portugiesisch | Russisch | Chinesisch | Japanisch |
|---|---|---|---|---|---|---|---|
| Training | workout | séance | entrenamiento | treino | тренировка | 训练 | トレーニング |
| Einheit (Vergleich) | session | séance | sesión | sessão | тренировка | 训练 | セッション |
| Satz | set | série | serie | série | подход | 组 | セット |
| Wiederholung, Wdh | rep | répétition, rép. | repetición, rep | repetição, rep | повторение, повт. | 次 | 回 |
| Übung | exercise | exercice | ejercicio | exercício | упражнение | 动作 | 種目 |
| Arbeitssatz | work set | série de travail | serie efectiva | série válida | рабочий подход | 正式组 | 本セット |
| Aufwärmsatz | warm-up set | série d’échauffement | serie de calentamiento | série de aquecimento | разминочный подход | 热身组 | ウォームアップセット |
| Unterstützung (assistierte Übung) | assistance | assistance | asistencia | assistência | поддержка | 辅助 | アシスト |
| negativ (nur Abwärtsbewegung) | negative | négatif | negativo | negativo | негативный | 离心 | ネガティブ |
| Deload | deload | décharge | descarga | deload | разгрузка | 减量 | ディロード |
| Backoff | back-off | back-off | back-off | back-off | облегчённый подход, снижение | 回退 | バックオフ |
| Bis zum Versagen | to failure | jusqu’à l’échec | al fallo | até a falha | до отказа | 力竭 | 限界まで |
| Rekord | record, PR | record | récord | recorde | рекорд | 纪录 | 自己ベスト |
| Trainingsplan | plan | plan | plan | plano | план | 计划 | プラン |
| Meta-Plan | meta plan | méta-plan | metaplan | metaplano | метаплан | 元计划 | メタプラン |
| Workout (Plan im Meta-Plan) | workout | séance | entrenamiento | treino | тренировка | 训练 | トレーニング |
| Progression | progression | progression | progresión | progressão | прогрессия | 进阶 | プログレッション |
| Trainingsmaximum | training max | max d’entraînement | máximo de entrenamiento | máximo de treino | тренировочный максимум | 训练最大重量 | トレーニングマックス |
| Programm (Meta-Plan mit Wochen) | program | programme | programa | programa | программа | 方案 | プログラム |
| Zyklus (alle Wochen eines Programms) | cycle | cycle | ciclo | ciclo | цикл | 周期 | サイクル |
| Topsatz (steuernder Satz) | top set | série principale | serie principal | série principal | главный подход | 顶组 | トップセット |
| so viele Wiederholungen wie möglich (AMRAP) | as many reps as possible | autant de répétitions que possible | todas las repeticiones que puedas | o máximo de repetições | как можно больше повторений | 尽量多做 | できるだけ多く |
| rechnet mit (Bezugsübung) | based on | basé sur | basado en | baseado em | расчёт от | 按…计算 | …をもとに計算 |
| Cardio | cardio | cardio | cardio | cardio | кардио | 有氧 | 有酸素 |
| durchgehend (Cardio) | steady | continu | continuo | contínuo | без пауз | 持续 | 持続 |
| Intervalle | intervals | intervalles | intervalos | intervalos | интервалы | 间歇 | インターバル |
| Runde (Intervalle) | round | tour | ronda | rodada | раунд | 轮 | ラウンド |
| Belastung (Intervalle) | work | effort | esfuerzo | esforço | нагрузка | 运动 | 運動 |
| Block (ein Cardio-Eintrag) | block | bloc | bloque | bloco | блок | 段 | ブロック |
| Strecke | distance | distance | distancia | distância | дистанция | 距离 | 距離 |
| Tempo (Zeit je Strecke) | pace | allure | ritmo | ritmo | темп | 配速 | ペース |
| Kategorie | category | catégorie | categoría | categoria | категория | 类别 | カテゴリ |
| Pause | rest | repos | descanso | descanso | отдых | 休息 | 休憩 |
| Check-in | check-in | check-in | check-in | check-in | чек-ин | 状态打卡 | チェックイン |
| Muskelkater | soreness | courbatures | agujetas | dor muscular | крепатура | 肌肉酸痛 | 筋肉痛 |
| Evidenz | evidence | preuves | evidencia | evidência | достоверность | 依据 | 根拠 |
| Erfolge | achievements | succès | logros | conquistas | достижения | 成就 | 実績 |
| Stufe (Trophäe) | tier | palier | rango | patamar | ступень | 阶 | ランク |
| Marke (Meilenstein) | mark | cap | hito | marco | рубеж | 里程碑 | マイルストーン |
| Rast (Heldenreise) | league | lieue | legua | légua | поприще | 里 | 里 |
| Wiederherstellungspunkt | restore point | point de restauration | punto de restauración | ponto de restauração | точка восстановления | 恢复点 | 復元ポイント |
| ersetzen (Übung im Training) | replace | remplacer | reemplazar | substituir | заменить | 替换 | 置き換える |
| Alternative (Übung im Plan) | alternative | alternative | alternativa | alternativa | альтернатива | 替代动作 | 代替種目 |
| Verlauf (einer Übung) | history | historique | historial | histórico | история | 历史 | 履歴 |

„AMRAP“ steht in keiner Sprache in der Oberfläche. Im Satz steht die Mindestzahl mit einem Plus („3+“), sonst die Umschreibung aus der Tabelle. „TM“ ist die Kurzform von Trainingsmaximum für enge Zeilen (ru ТМ); daneben steht ausgeschrieben, was gemeint ist, und TalkBack und VoiceOver lesen das ganze Wort.

Eigennamen bleiben, wie sie sind, oder folgen der üblichen Schreibung: Thrym (ru Трюм, zh 索列姆, ja スリュム), Mjölnir, Yggdrasil, Fenrir, Heimdall, Walhalla (fr/es/pt Valhalla, ru Вальхалла, zh 瓦尔哈拉, ja ヴァルハラ). Abkürzungen der Trainingslehre (RPE, RIR, e1RM, 1RM, MEV, MAV, MRV, XP) bleiben lateinisch; Russisch schreibt 1ПМ.

## Eine Sprache hinzufügen

1. Android: Ordner `values-<code>/` neben jedem `values/` mit übersetzbaren Texten (alle Module, auch `exercise_names.xml`), `ui_language_tag` auf den Sprachcode setzen.
2. `app/src/main/res/xml/locales_config.xml`, `localeFilters` in `app/build.gradle.kts` und `BuiltInExerciseNames.shippedLanguages` um die Sprache ergänzen; `BuiltInExerciseNamesTest` prüft, dass Liste und `locales_config.xml` übereinstimmen.
3. iOS: Lokalisierung in `Localizable.xcstrings` und `Exercises.xcstrings`, Sprache in `CFBundleLocalizations` (`iosApp/ThrymIOS/Info.plist` und `iosApp/project.yml`) und `KNOWN_REGIONS` in `iosApp/generate_project.py`, danach den Generator laufen lassen. `LocalizationTests` und `StringCatalogTests` listen die Sprachen.
4. `TRANSLATIONS` in `.github/scripts/check-translations.py` mit Ordner und Pluralkategorien ergänzen.
5. Store-Texte unter `fastlane/metadata/android/<code>/` und `fastlane/metadata/ios/<code>/`, die Bildtexte in `tools/store-screenshots/captions.json`, die App-Bilder in `docs/bilder/<lang>/`, die Website (`site/i18n/<lang>.json`, Sprachliste in `site/build.py`), diese Seite (Sprachcodes, Glossar) und den CHANGELOG nachziehen. Die Codes der Store-Ordner stehen in [`store/README.md`](store/README.md#dateien).
6. Die Namen der eingebauten Übungen müssen innerhalb der Sprache eindeutig sein; `StringCatalogTests` prüft das für iOS.
