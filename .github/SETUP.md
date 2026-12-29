# Attivazione della configurazione GitHub

I file in questa cartella preparano template, istruzioni, proprietari delle
review e workflow. Le modifiche alle impostazioni remote restano a carico dei
maintainer umani; aggiungere questi file non abilita da solo le protezioni.
I form delle issue devono essere pubblicati nel branch predefinito perché
GitHub li mostri; `CODEOWNERS` deve esistere nei branch di destinazione delle PR.

## Code owner e protezione dei branch

Il [CODEOWNERS](CODEOWNERS) assegna esclusivamente a **@CapHello e @giob22**
`.gitignore`, tutti i file di `.github/` e i file che i workflow eseguono:
gli script in `scripts/`, `pom.xml`, il Maven Wrapper (`mvnw`, `mvnw.cmd` e
`.mvn/`), il `Dockerfile` con `.dockerignore`, i file `docker-compose*.yml`,
`pom.xml` e `Dockerfile` del servizio di stato e della Rendicontazione, la
cartella `oscuramento/` e i file di build delle app in `app/`. Sugli altri file, senza un proprietario
generale, non parte più la richiesta automatica di review a tutto il team
`developers`. Resta comunque in vigore il ruleset di `main`: richiede almeno
un'approvazione da un revisore autorizzato diverso da chi ha effettuato l'ultimo
push, su qualunque file. Sui percorsi riservati vale anche il requisito
CODEOWNERS descritto sopra, e la stessa approvazione può soddisfare entrambi i
requisiti. Il ruleset attuale non impone invece la risoluzione delle
conversazioni prima del merge.

Dopo la pubblicazione umana dei file nel branch di destinazione:

1. Verificare che CapHello e giob22 abbiano accesso Write o superiore alla repo.
2. Verificare che il team `developers` esista, sia visibile e abbia Write.
3. In **Settings → Rules → Rulesets**, configurare una regola attiva per `main`
   (il repository non ha altri branch di integrazione); in alternativa adeguare le branch
   protection già esistenti.
4. Richiedere una Pull Request, almeno una approvazione e **Require review from
   Code Owners**. Per i percorsi riservati l'approvazione deve provenire da
   CapHello o giob22; se uno dei due è autore, serve l'altro.
5. Invalidare le approvazioni dopo modifiche sostanziali alla PR e richiedere
   la risoluzione delle conversazioni prima del merge.
6. Impedire force push e cancellazione dei branch protetti; controllare che
   bypass di amministratori, app o ruoli non aggirino la review richiesta.
7. Non selezionare controlli di stato obbligatori: per scelta del team nessun
   workflow blocca il merge su `main`. Chi approva una PR ne guarda l'esito
   (in particolare **Build e test Java**, **Test JavaScript**, le due
   **Vulnerabilità** di Revisione dipendenze e **CodeQL**) e non integra con
   controlli falliti senza averne chiarito il motivo nella conversazione.

Una delle due approvazioni è sufficiente: `CODEOWNERS` non richiede che
approvino entrambi. Non limita chi può creare modifiche o proporre PR. La regola
organizzativa è che i cambiamenti ai percorsi riservati siano concordati con i
due maintainer; il blocco tecnico ottenibile con questa configurazione riguarda
l'integrazione senza la loro review. Un file YAML in `.github/` non crea permessi
GitHub di scrittura per percorso.

Riferimento: [code owner e protezioni](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/about-code-owners).

Il merge si esegue manualmente dopo le approvazioni richieste dal ruleset.

## Rilascio delle app

Il workflow [App desktop e mobile](workflows/app.yml) firma l'APK e pubblica gli
aggiornamenti che le app installate scaricano da sole. Lo protegge un
environment, da configurare prima del prossimo tag `app-v*`:

1. In **Settings → Environments** creare `app-release`, con **Required
   reviewers** CapHello e giob22 e **Prevent self-review**. In **Deployment
   branches and tags** ammettere solo i tag `app-v*`.
2. Aggiungere all'environment i secret `ANDROID_KEYSTORE_BASE64`,
   `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` e `ANDROID_KEY_PASSWORD`, poi
   **cancellarli dai secret del repository**: finché restano lì li legge anche un
   workflow modificato su un altro ramo. `PICUS_GOOGLE_SERVICES_JSON` resta nel
   repository, perché serve anche alle pull request.
3. In **Settings → Rules → Rulesets** limitare ai code owner creazione, modifica e
   cancellazione dei tag `app-v*` e `app-ultima`. Il workflow aggiorna `app-ultima`
   con `GITHUB_TOKEN`: controllare con un rilascio che la regola non lo blocchi.

Se l'environment non esiste GitHub lo crea vuoto alla prima esecuzione, senza
revisori: il rilascio procede senza approvazione.

## Issue e Project

I form seguono le sette categorie del template del corso: Epic, User Story,
Quality Scenario, Architecture Task, Technical Task, Spike e Bug.
Verificare che il tipo nativo `Epic` esista prima di usare il relativo form.
In aggiunta è disponibile [Domanda al committente](ISSUE_TEMPLATE/question.yml),
con tipo nativo `Question` e un solo campo di testo obbligatorio. Verificare
che `Question` sia abilitato nell'organizzazione e disponibile nella repository.
Le etichette sono elencate in [labels.yml](labels.yml); il file è un elenco
di riferimento e non le crea automaticamente su GitHub.

L'allineamento dei campi, delle viste e dei filtri del Project e le eventuali
automazioni di classificazione saranno concordati insieme alla configurazione
di collaborazione. I form non assegnano persone o sprint automaticamente.
Non modificare gli elementi esistenti del backlog senza una revisione del team.

Nel [Project](https://github.com/orgs/Pinguini-alla-Fragola/projects/2/workflows),
`Item closed` è configurato per le issue e `Pull request merged` porta a
`Done` le PR integrate. Le transizioni delle issue tengono conto anche della
sincronizzazione con il loro stato nativo.

## Workflow e dipendenze

[Documentazione](workflows/docs.yml) verifica Markdown e link locali; i link web
non vengono interrogati. Le regole sono volutamente leggere e non impongono
limiti alle righe o uno stile delle tabelle. Non vengono eseguite correzioni
automatiche né commit dei risultati. Word e PDF richiedono una review visiva:
questi controlli non ne verificano l'impaginazione.

[Link esterni](workflows/link-esterni.yml) verifica gli URL HTTP e HTTPS
nella documentazione ogni lunedì alle 09:35, ora di Roma. Il risultato
compare nel riepilogo di Actions. Il workflow supporta anche **Run workflow**.

[Etichette delle PR](workflows/labeler.yml) applica
[`documentation`, `ci`, `frontend`, `backend` e `test`](labeler.yml) in base ai
percorsi del diff. `backend` segnala modifiche al codice Java applicativo o
ai file sotto `src/main/resources/db/` e può comparire insieme a `test`.
`documentation` richiede percorsi documentali per tutti i file elencati da
GitHub. Il job aggiunge le etichette corrispondenti all'apertura,
alla riapertura e a ogni push sulla PR. Le etichette già presenti si conservano
e chi fa la review può rimuovere quelle non più pertinenti. L'azione legge
la configurazione via API allo SHA dell'evento, senza checkout.

Il job copre le PR interne verso qualsiasi ramo, incluso `ops/demo-vps`.
In `scripts/demo/` riconosce i file del deploy e del proxy (`ci`), le pagine
e le risorse web (`frontend`), il gateway degli inviti (`backend`) e i file
`test_*.py` (`test`). La destinazione da sola non determina le etichette.

[Java CI](workflows/ci.yml) esige il Maven Wrapper e usa Java 25 con `verify`;
sulle PR che modificano soltanto documentazione salta la suite. I test Java
girano divisi in tre job paralleli (**Test Java (parte N)**): il job **Prepara i
test Java** assegna ogni classe di test a una sola parte con
[suddividi_test_java.py](../scripts/suddividi_test_java.py), bilanciando le parti
sui tempi per classe dell'ultima esecuzione riuscita, tenuti nella cache di
GitHub Actions. Il job **Build e test Java** riunisce le parti: fallisce se ne
fallisce una, scrive nel riepilogo quanti test sono stati eseguiti e, quando
serve la copertura, unisce i dati JaCoCo delle parti, scrive il report e applica
la soglia del profilo `coverage` (righe 95%, rami 83% sul totale). Per cambiare
il numero di parti vanno aggiornati insieme `PARTI` e la matrice del job `test`.
L'uscita completa di ogni test non va più nella console ma nei file di
`target/surefire-reports`, conservati per 30 giorni come artefatti
**report-test-java-N**. Su `main` genera automaticamente il report JaCoCo.
Per generarlo su un altro branch della repository, aprire **Actions → Java CI →
Run workflow**, selezionare il branch e attivare **Genera il report JaCoCo**.
A fine esecuzione il report compare tra gli artefatti come **copertura-java**.
I workflow che usano Java configurano Temurin 25 con l'action locale
[setup-java-picus](actions/setup-java-picus/action.yml), tranne il job Sonar
descritto sotto. La cache Maven ha una chiave per workflow e job e si salva
solo se il job riesce: un job che scarica meno dipendenze o che fallisce a metà
non lascia agli altri una cache incompleta. `.mvn/maven.config` fa ripetere
fino a sei volte, a intervalli crescenti, i download che Maven Central rifiuta
con 429 o 503.

Per i push su `main` e le PR interne verso `main`, Java CI invia anche
l'analisi a SonarQube Cloud con la copertura JaCoCo e quella JavaScript, cioè
il report lcov di `node --test` misurato nel job di build. Se il report manca
o non contiene sorgenti JavaScript, il job di build fallisce. L'analisi gira nel
job **Analisi SonarQube Cloud**, l'unico con il permesso `id-token`, sulle
classi e sui report della build, senza rieseguire i test. Quel job non esegue
nessun file del checkout della PR: configura Java con `actions/setup-java`
fissata per SHA invece dell'action locale e analizza con lo scanner ufficiale
`SonarSource/sonarqube-scan-action`, anch'esso fissato per SHA, invece del
Maven Wrapper. Il classpath per `sonar.java.libraries` lo scrive il job di
build e i jar arrivano dalla cache Maven salvata da quel job, che qui si legge
soltanto. È l'unica analisi del
progetto: l'analisi automatica di SonarQube Cloud deve restare disattivata,
altrimenti quella della CI viene rifiutata. Sorgenti analizzati ed esclusioni
dalle duplicazioni sono indicati nel workflow.

Su `ops/demo-vps` Sonar è disattivato per impostazione predefinita. I test
ordinari e l'etichettatore restano attivi. Per abilitare l'analisi sui push,
sulle PR interne verso la demo e sugli avvii manuali del ramo, seguire questi passaggi.

1. Verificare che il [piano SonarQube Cloud](https://docs.sonarsource.com/sonarqube-cloud/administering-sonarcloud/managing-subscription/subscription-plans)
   consenta analisi su più rami. Free copre solo il ramo principale e le PR dirette a quel ramo.
2. Prima di analizzare la demo, in **Branches** includere `ops/demo-vps` nel
   [modello dei rami di lunga durata](https://docs.sonarsource.com/sonarqube-cloud/managing-your-projects/project-analysis/long-lived-branch-pattern).
   Se si parte dal valore predefinito, usare `(branch|release)-.*|ops/demo-vps`.
3. In GitHub, sotto **Settings → Secrets and variables → Actions → Variables**,
   creare la variabile del repository `SONAR_OPS_DEMO_VPS` con valore `true`.
4. Dopo l'allineamento da `main`, avviare **Actions → Java CI → Run workflow**
   su `ops/demo-vps` per inizializzare la base di confronto senza avviare un deploy.
   Controllare che il ramo compaia in Sonar prima di verificare le PR.

Sonar analizza `scripts/demo/` distinguendo i test Python dai sorgenti.
I report attuali non misurano gli script della demo, quindi quel percorso
è escluso dal solo calcolo della copertura.

[Avvio Docker](workflows/docker-smoke.yml) costruisce l'immagine con la cache
di GitHub Actions, avvia lo stack Compose con un database vuoto e verifica
`/login` quando cambiano il codice in `src/main`, la build o i file Docker.

[JavaScript CI](workflows/javascript.yml) esegue `node --test src/test/js/*.test.mjs servizio-stato/src/test/js/*.test.mjs app/desktop/test/*.test.mjs`
con Node.js 24 sulle pull request, sui push a `main` e su avvio manuale.

[Verifica diagrammi](workflows/diagrams.yml) rigenera i sorgenti Mermaid, PlantUML
e DOT interessati dalle modifiche. Ogni sorgente deve avere un'anteprima SVG
versionata. Il confronto usa i testi, i riferimenti dei collegamenti Mermaid,
PlantUML e DOT e l'ordine dei messaggi PlantUML, indipendentemente dalle coordinate.
Per i PNG presenti controlla il formato, i checksum dei blocchi e la decodifica.
Una modifica a uno stile `.iuml` verifica tutti i sorgenti PlantUML.
L'avvio da **Actions → Verifica
diagrammi → Run workflow** controlla l'intero insieme di diagrammi.

[Deploy demo VPS](workflows/deploy-demo.yml) avvia il rilascio dopo ogni push
su `main` o su `ops/demo-vps`. Da **Actions → Deploy demo VPS → Run workflow**
si può scegliere uno dei due branch. Su `main` gira solo `richiedi`, che avvia
il workflow su `ops/demo-vps`. Su quel branch il workflow integra `main`,
collauda il commit risultante e usa gli script di rilascio della demo.

In **Settings → Environments → demo-vps** configura un revisore obbligatorio,
consenti il deploy da `ops/demo-vps` e imposta le variabili `DEMO_VPS_HOST` e
`DEMO_VPS_KNOWN_HOSTS` e il secret `DEMO_VPS_SSH_KEY`. Il job **Pubblica sul
VPS** ha un gruppo di concorrenza: resta in attesa di approvazione solo
l'esecuzione più recente e GitHub annulla quella che aspettava, così non si
può approvare uno SHA superato.

Su `ops/demo-vps` vanno solo file di esercizio: script, override Compose e
configurazione del proxy. Il codice dell'applicazione (`src/`,
`servizio-stato/src/`, i `pom.xml`) arriva da `main`, dove lo prova la CI; una
modifica presente solo sul branch demo può far fallire il collaudo o il merge
automatico al primo merge su `main` che tocca gli stessi file. Il job di
allineamento elenca nel riepilogo, con un avviso, i file applicativi che il
branch demo ha in più rispetto a `main`: vanno riportati su `main`.
[Guida operativa sul branch demo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/ops/demo-vps/docs/deploy-demo/README.md).

In **Settings → Actions → General** mantenere il token di default in sola
lettura, limitare le Action consentite a quelle revisionate e non abilitare
la creazione/approvazione automatica delle PR. Le Action nei workflow sono
fissate a SHA completo e il checkout non conserva credenziali Git. In
[Revisione dipendenze](workflows/dependency-review.yml) l'immagine di
OSV-Scanner è usata come container `docker://` fissato per digest e il plugin
CycloneDX è invocato con la versione esplicita: Dependabot non aggiorna questi
riferimenti, quindi digest, versione e commenti vanno aggiornati a mano. Non
eseguire codice delle PR in workflow privilegiati `pull_request_target`.

La [configurazione Dependabot](dependabot.yml) copre GitHub Actions, Maven,
Docker e Docker Compose, con limite delle PR di versione pari a zero. Gli
aggiornamenti e i commit restano umani. Abilitare **Dependabot alerts**, ma
lasciare disattivate le PR automatiche di **Dependabot security updates** se si
mantiene questa policy. Per Maven quegli alert vedono comunque solo le
dipendenze dirette dichiarate nel `pom.xml`.

[Vulnerabilità di main](workflows/vulnerabilita-main.yml) copre ciò che i
controlli sulle PR non vedono: un advisory pubblicato dopo il merge su una
libreria o un'immagine già presenti in `main`. Parte ogni lunedì mattina, a
ogni push su `main` che cambia i `pom.xml`, i `Dockerfile` o i file Compose,
e a mano da Actions. Genera gli SBOM completi dei tre progetti Maven con lo
stesso plugin CycloneDX. Legge i servizi da `docker compose config` con tutti
i profili: costruisce senza pubblicarle, con `docker compose build`, le
immagini dei servizi con `build` (`picus-webapp`, `picus-rendicontazione`,
`picus-stato` e `picus-oscuramento`, dal sorgente fissato a commit), scarica le
immagini esterne (PostgreSQL, RabbitMQ, Grafana OTel LGTM e Mailpit) e le analizza con la stessa immagine di
OSV-Scanner. I risultati diventano alert in **Security → Code scanning**, una
categoria `osv-maven` e una `osv-immagine-<nome>` per immagine (per i servizi
costruiti il nome è quello del servizio); un alert si chiude da solo alla
prima esecuzione che non trova più la vulnerabilità. Il workflow non apre PR
e non è un controllo da rendere obbligatorio. I code owner rivedono gli alert aperti ogni lunedì, dopo
l'esecuzione programmata: aggiornano la dipendenza o il digest con un commit
umano, oppure chiudono l'alert spiegando perché non si applica.

[Revisione dipendenze](workflows/dependency-review.yml) ha due controlli. Il
primo, **Vulnerabilità delle dipendenze introdotte**, confronta il dependency
graph della PR con quello della base e fallisce se la PR introduce dipendenze
con vulnerabilità note di gravità `moderate` o superiore. Richiede il
dependency graph attivo nelle impostazioni della repository. Per Maven quel
grafo contiene solo le dipendenze dirette del `pom.xml`, quasi sempre senza
versione, quindi non vede un cambio di parent, BOM o dipendenza transitiva. Il
secondo, **Vulnerabilità nel grafo Maven risolto**, fa risolvere il grafo a
Maven: per ciascuno dei tre progetti il plugin CycloneDX genera uno SBOM con
tutte le dipendenze tranne quelle di test, per il merge commit della PR e per il
suo primo genitore, cioè la base effettiva come in Java CI. OSV-Scanner analizza
gli SBOM della PR e quelli della base e il
controllo fallisce per ogni vulnerabilità nota presente solo nella PR, di
qualunque gravità. Il riepilogo della run riporta il numero di componenti degli
SBOM; SBOM e risultati restano 7 giorni nell'artefatto
**sbom-e-vulnerabilita-maven**. Il job esegue Maven sul codice della PR, quindi
ha solo il permesso `contents: read` e nessun secret.

Riferimenti: [sicurezza delle Action](https://docs.github.com/en/actions/reference/security/secure-use)
e [opzioni Dependabot](https://docs.github.com/en/code-security/reference/supply-chain-security/dependabot-options-reference).

## Pubblicazione del Javadoc e della copertura dei test

[Controllo Javadoc](workflows/javadoc-pr.yml) esegue la stessa verifica delle
API pubbliche prima del merge delle PR che modificano sorgenti o configurazione
della build e della documentazione Java.

Il workflow [Pubblica Javadoc](workflows/javadoc.yml) si avvia dopo una
[Java CI](workflows/ci.yml) riuscita su `main`. Genera i Javadoc con Java 25,
verifica le API pubbliche e aggiunge in `copertura/` il report JaCoCo dello
stesso commit, con il tema PICUS applicato dalla CI. Aggiorna il branch
`javadoc` quando i file cambiano e pubblica lo stesso sito su GitHub Pages.

Un maintainer abilita la pubblicazione in
[Settings → Pages](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/settings/pages)
selezionando **GitHub Actions** in **Build and deployment → Source**.
Se l'ambiente `github-pages` ha regole di deploy, queste devono consentire
`main`. GitHub Pages riceve l'artefatto del workflow perché i push eseguiti
con `GITHUB_TOKEN` sul branch di output non avviano una build Pages.
[Configurazione della sorgente](https://docs.github.com/en/pages/getting-started-with-github-pages/configuring-a-publishing-source-for-your-github-pages-site)

Per ripetere la pubblicazione, usa **Actions → Pubblica Javadoc → Run workflow**
su `main` se l'artefatto della Java CI per il commit corrente è ancora
disponibile. Per rigenerarlo, avvia **Java CI** su `main`. L'URL compare
nell'ambiente `github-pages` dopo il deploy. La landing di PICUS mostra il
link **Copertura dei test** quando il report è disponibile sul dominio dei Javadoc.

## Sicurezza e accesso

### CFG-05: secret scanning e segnalazioni private

Con un account amministratore della repository, aprire
[Settings → Advanced Security](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/settings/security_analysis).

1. Cercare **Secret Protection** o **Secret scanning**. Se compare **Enable**,
   abilitare la funzione e confermare. Nelle repository pubbliche la scansione
   è gratuita; se risulta già **Enabled**, non occorre riattivarla. La sola
   assenza di alert non dimostra che la scansione sia disattivata.
2. Nella stessa pagina, abilitare **Private vulnerability reporting**. È
   l'impostazione che rende operativo il canale della
   [Security policy](SECURITY.md).
3. Verificare in **Security → Secret scanning** che la funzione sia attiva.
   In **Security → Advisories** verificare il pulsante **Report a vulnerability**,
   disponibile ai segnalanti quando le segnalazioni private sono abilitate.

Se un'impostazione è bloccata da una configurazione dell'organizzazione,
deve intervenire un owner o security manager dell'organizzazione.
La **Push protection** è una protezione aggiuntiva da verificare nella stessa
pagina: il suo stato non coincide con quello del secret scanning.

Riferimenti: [abilitare secret scanning](https://docs.github.com/en/code-security/how-tos/secure-your-secrets/detect-secret-leaks/enable-secret-scanning)
e [configurare le segnalazioni private](https://docs.github.com/en/code-security/how-tos/report-and-fix-vulnerabilities/configure-vulnerability-reporting/configure-for-a-repository).

### Altri controlli di sicurezza

La scansione del codice usa il workflow [CodeQL](workflows/codeql.yml) in
configurazione avanzata: analizza Java, JavaScript e i workflow GitHub Actions
senza compilare il progetto, sulle PR, sui push a `main` e ogni lunedì. In
**Settings → Advanced Security** lasciare disattivato il *default setup* di
CodeQL: con il default setup attivo, i risultati del workflow vengono rifiutati.

Verificare i permessi dei team dopo il trasferimento: assegnare solo gli accessi
necessari e limitare il ruolo Admin ai maintainer che gestiscono la repository.
Credenziali CI eventuali vanno in GitHub Secrets; non in file, template o issue.

Riferimento: [impostazioni di sicurezza](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/enabling-features-for-your-repository/managing-security-and-analysis-settings-for-your-repository).

## Bozza di release dello sprint

In **Actions → Prepara la release dello sprint → Run workflow**, selezionare
`main` e indicare il tag dello sprint già presente su GitHub. Il
[workflow](workflows/release-sprint.yml) esegue `verify` sul commit del tag,
quindi genera `PICUS.jar` solo se build e test riescono, e allega il PDF di
progetto e `SHA256SUMS` con i checksum dei due file. La bozza contiene le
[note di rilascio generate](release.yml) e il riepilogo della run contiene
il link per aprirla. Si può ripetere l'esecuzione per completare la bozza:
se un allegato manca o il suo digest SHA-256 su GitHub non corrisponde alla
build, il workflow toglie `SHA256SUMS`, ricarica JAR e PDF, ne verifica i
digest e solo allora pubblica di nuovo `SHA256SUMS`, così i checksum restano
coerenti con il JAR.

## Burndown: perimetro e aggiornamento

Il [calcolo](../scripts/burndown.py) conta soltanto le issue di tipo nativo `Task`,
cioè i task tecnici. Story, Epic, Bug, Question, Pull Request e bozze non entrano
in scope, completati e rimanenti. Gli item restano nel Project e possono mantenere
l'iterazione; non occorre spostarli per correggere il grafico.

I punti di un task sono solo il valore del campo `Estimate`: la taglia `Size`
non viene usata. Un task senza `Estimate` vale 0 punti, quindi va stimato per
comparire nel grafico. Il riepilogo della run elenca i task dello sprint
senza stima e quelli `In progress` senza assegnatario, con i link alle issue.

Il [workflow](workflows/burndown.yml) usa la data di inizio dei task solo per
lo Sprint 4 (`START_DATE_ITERATION_ID=c05107b5`). Se il campo viene rinominato
nel Project, aggiornare `START_DATE_FIELD` nel workflow (valore predefinito
`Start date`). Il grafico conteggia ogni task a partire dalla data indicata,
alle 00:00 UTC. Un task datato 4 dicembre 2026 entra
quindi nel totale iniziale anche se aggiunto al Project più tardi. Fino al suo
inserimento pesa per intero, salvo una chiusura già registrata. Le date dei
passaggi di stato e il calcolo dei punti restano invariati.

Per gli altri sprint e per i task privi di `Start date` vale la data di inserimento
nel Project. I task inseriti nel primo giorno di planning contano fin dall’inizio.
In locale si può riprodurre lo stesso calcolo impostando
`START_DATE_ITERATION_ID=c05107b5`. Senza questa variabile tutti gli sprint
usano la data di inserimento.

Il secret `PROJECT_TOKEN` serve solo a leggere il Project: usare un token a
grana fine con l'organizzazione come proprietario e il solo permesso
**Projects** in lettura. Il push su `burndown-data` usa il `GITHUB_TOKEN` del
workflow. Dopo aver configurato il nuovo token, revocare il token classico con
scope `repo`.

Dopo aver integrato i file in `main`, aprire **Actions → burndown → Run workflow**,
selezionare `main` e lasciare vuoto il titolo per aggiornare l'iterazione corrente.
Il workflow verifica il filtro prima di generare CSV e SVG e pubblica il grafico
su `burndown-data`. Il README mostrerà la nuova versione dopo l'esecuzione;
gli sprint già conclusi non vengono rigenerati dal normale aggiornamento.

Per rigenerare lo storico dello Sprint 4, inserire `Sprint 4 - Costruzione 3 e finalizzazione`
in `iteration_title` (`ITERATION_TITLE` in locale). Conservare l’ID anche a sprint
chiuso per includere dal primo giorno i task con data di inizio al 4 dicembre.
Questa esecuzione aggiorna anche `burndown-latest.svg` nel README. Per tornare
allo sprint corrente, rilanciare il workflow con il titolo vuoto.

Per controllare i test in locale:

```bash
python -m unittest discover -s scripts -p 'test_burndown.py'
```

[Python CI](workflows/python.yml) esegue tutti i test degli script, sulle pull
request e sui push a `main`. Le dipendenze sono in
`scripts/requirements-test.txt`, controllate da Dependabot. In locale:

```bash
python -m pip install -r scripts/requirements-test.txt
python -m unittest discover -s scripts -p 'test_*.py'
```
