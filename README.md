# Společný nákup · Android 1.0.1

Aplikace pro soukromé a sdílené nákupní košíky. Jan Carbol / OpenAI.

## Funkce
- Jméno nebo přezdívka, anonymní Firebase účet.
- Neomezený počet košíků (soukromé a sdílené), připojení pomocí náhodného 32znakového kódu.
- Ve všech košících přednastavené obchody i možnost přidat vlastní.
- Přidávání, úprava, přesun a mazání položek, množství, poznámka, autor.
- Živá synchronizace Firestore, místní cache a fronta offline změn.
- Diktování přes systémové rozpoznávání češtiny, našeptávání z položek daného košíku.
- Odškrtávání nákupu, jméno kupujícího, historie a obnovení položky z historie.
- Zobrazení stavu synchronizace a počtu členů.

## Nastavení Firebase (jednorázově)
1. V [Firebase Console](https://console.firebase.google.com/) založte samostatný projekt (např. Spolecny-nakup), ideálně bez Analytics.
2. V projektu zaregistrujte Android aplikaci s **přesným názvem balíčku `cz.carbol.spolecnynakup`**. Stáhněte její `google-services.json`.
3. V Authentication → Sign-in method povolte Anonymous.
4. V Firestore Database vytvořte databázi v produkčním režimu, ideálně v evropské oblasti. V záložce Rules publikujte celý obsah [firestore.rules](firestore.rules). Nepoužívejte otevřená testovací pravidla.
5. Při prvním spuštění APK vyberte konfigurační soubor. Všichni členové používají konfiguraci stejného Firebase projektu. Alternativně před sestavením vložte soubor do `app/src/main/assets/google-services.json` (ignorován Gitem), nebo do repository secret `FIREBASE_CONFIG_JSON` pro CI. V žádném případě nevkládejte servisní účty, soukromé podpisové klíče ani jiná privilegovaná přístupová data do veřejného repozitáře.

## Sestavení
Android 8.0+ (API 26). JDK 17, Android SDK 35, Gradle 8.9.
Otevřete v Android Studiu (nebo použijte `gradle assembleDebug`). Testovací APK vytvoří také GitHub Actions (Actions → Android APK → příslušný běh → Artifacts).

Pozor: testovací APK z různých běhů mohou mít odlišné debug podpisy. Instalace nové podepsané verze přes původní vyžaduje stejný podpis. Neodinstalovávejte aplikaci se soukromými košíky, pokud nemáte řešení obnovy identity. Stabilní veřejná vydání vyžadují soukromý release klíč a konfiguraci CI.

## Bezpečnost a omezení
- Firestore pravidla umožňují čtení košíku i jeho položek pouze členům. Soukromý košík nejde připojit ani se znalostí ID.
- Náhodný pozvánkový kód sdíleného košíku je dlouhodobý tajný klíč; každý, kdo jej zná, se může připojit. Nepublikujte jej veřejně. V této verzi není rotace kódu ani odebírání cizích členů.
- Anonymní identita zůstává na konkrétní instalaci. Při smazání dat/odinstalaci nelze bez doplnění trvalého přihlášení zaručit obnovení soukromých košíků. Jméno slouží pouze k zobrazení, nikoli k ověřování identity.
- Souběžné úpravy stejného pole používají poslední přijatý zápis. Při prvotním připojení či připojení k novému košíku je vyžadován internet. Offline stav je místní cache, která nemusí být aktuální.
- Produkční provoz vyžaduje nasazená pravidla a ověření synchronizace na dvou telefonech.

## Veřejná vydání od 1.0.1
Aktuální podepsané APK je na [GitHub Releases](https://github.com/carbik007/Spolecny-nakup/releases/latest). GitHub Actions sestaví a ověří release APK s konfigurací Firebase a stálým podpisem. Nové vydání vznikne při změně versionName; pro každou aktualizaci navyšte také versionCode.
Konfigurace je uložena v repository secret `FIREBASE_CONFIG_JSON`, podpisový balíček v `ANDROID_SIGNING_BUNDLE`. Nepublikujte zálohu podpisu. První testovací APK 1.0.0 má jiný podpis; musí se odinstalovat před první instalací podepsaného vydání 1.0.1 (pozor na ztrátu anonymní identity a soukromých košíků).
Aplikace kontroluje nová veřejná vydání při spuštění, ručně také v Nastavení. Stažení a instalaci potvrzuje uživatel.

## Verze 1.1.0 – poukazy, kupony, karty a fotografie

- V každém soukromém či sdíleném košíku je nová sekce Poukazy a karty, dostupná i z úvodní obrazovky. Dárkové poukazy a slevové kupony mají volitelné datum platnosti, hodnotu/slevu, kód, poznámku, fotografii a stav využití; všechny změny se synchronizují mezi členy košíku.
- Věrnostní karty umožňují načíst čárový kód/EAN fotoaparátem, ruční zadání, fotografii celé karty a zobrazení kódu s vysokým jasem. O použitelnosti digitální kopie rozhoduje obchod.
- Fotografie nákupních položek lze vyfotit nebo vybrat z galerie, zobrazit a odebrat. JPEG je zmenšen na nejvýše 1500 px na delší straně a 175 kB, ukládá se do Firestore (nevyžaduje Firebase Storage). Platí kvóty Firestore.
- Volitelné denní upozornění na nevyužité poukazy a kupony do 7 dní před expirací; Android může zpozdit kontrolu na pozadí. Přístup do wallet a k fotografiím mají pouze členové košíku. Aktualizujte Firestore Rules před instalací 1.1.0.
- Účtenky ani záruky nejsou součástí.

## Verze 1.1.1 – správa košíků
V nabídce ⋮ na úvodní obrazovce a Nastavení → Správa košíku může vlastník změnit název, typ (soukromý/sdílený) a trvale smazat košík. Změna na soukromý odstraní všechna ostatní členství; při opětovném sdílení bude původní pozvánkový kód znovu platný. Smazání vyžaduje internet a potvrzení, nejprve uzamkne zápisy, odstraní položky i peněženku po dávkách a zanechá pouze minimální nepřístupný záznam proti opětovnému použití ID. Při přerušení lze mazání dokončit. Ostatní členové mohou košík opustit. Aktualizujte Firestore Rules před instalací 1.1.1.

## Verze 1.2.0 – samostatná peněženka
Úvodní obrazovka má pevnou sekci Věrnostní karty, poukazy a kupony se vstupem Soukromé / Sdílené. Po otevření zobrazuje přímo všechny dostupné záznamy, s filtrem podle typu; nákupní košíky už neobsahují vstup do peněženky. Nové záznamy se ukládají do oddělených peněženek (soukromá se vytváří při prvním přidání, sdílená má vlastní pozvánku a správu členství). Existující záznamy jsou stále zobrazeny přímo, bez nutnosti vybrat košík. Vlastní starý košík pojmenovaný „Věrnostní karty“ (včetně uvedeného překlepu) se automaticky převede na peněženku, pokud obsahuje záznamy peněženky a nemá nákupní položky ani historii; stejného převodu lze dosáhnout ručně přes nabídku košíku. Členství, pozvánka i obsah zůstávají. U starých smíšených košíků zůstávají původní záznamy fyzicky v původním úložišti, ale zobrazují se v samostatné sekci; smazání těchto košíků je nadále smaže také. Pro úplnou kompatibilitu aktualizujte všechny telefony na 1.2.0. IKEA je trvale k dispozici i ve stávajících nákupních košících; při zadání obchodu v peněžence se nabízí v nápovědě. Před instalací aktualizujte Firestore Rules.

## Verze 1.3.0 – přehled nákupů a expirací
Na úvodní obrazovce jsou nejprve rozpracované nákupní košíky s obchody, počtem zakoupených a zbývajících položek a ukazatelem průběhu. Jsou řazeny podle dostupných časů vytvoření/potvrzení položek a posledního otevření na tomto telefonu; prázdné jsou přesunuty pod peněženku. Samostatná peněženka zobrazuje končící nevyužité kupony a poukazy ze soukromých i sdílených úložišť. Klepnutí otevře detail včetně kódu či fotografie. Barvy označují platnost: 0–3 dny červená, 4–7 oranžová, 8–30 žlutá, více než 30 zelená, po expiraci šedá. V Nastavení → Upozornění na expiraci lze nastavit předstih 3/7/14/30 dní a vypnout denní oznámení Androidu nezávisle na přehledu na úvodní obrazovce. Firestore Rules zůstávají stejné jako u 1.2.0.

## Verze 1.3.1 – loga obchodů
Dodaná loga Albert, Billa, Drogerie, Globus, IKEA, Kaufland, Lidl, Penny a Tesco jsou součástí APK. Zobrazují se na přehledu košíků, u výběru obchodů, položek, poukazů, kuponů a věrnostních karet včetně upozornění na expiraci. Neznámé obchody mají univerzální ikonu. Loga se načítají lokálně, i bez internetu.

## Verze 1.3.2 – nová ikona a modernizace rozhraní
Schválená ikona sdíleného nákupního košíku. Jednotný vzhled dialogů, barevné primární a destruktivní akce, orámovaná sekundární tlačítka se zpětnou vazbou na stisk, modernější vstupní pole a upravené zarovnání výběru obchodů. Funkce a data zůstávají beze změny.
