# PICUS · Quarta review del gruppo 01

**Pinguini Alla Fragola · Software Architecture Design · 17 dicembre 2026**

Il Banco coordina le richieste delle organizzazioni partner territoriali (OPT). Il percorso principale termina quando la OPT conosce l’appuntamento concordato o il rifiuto definitivo. Le prestazioni effettivamente erogate sono rendicontate con dati aggregati trimestrali.

## Materiali della review

| Materiale | Dove consultarlo | Stato al 16 dicembre |
| --- | --- | --- |
| Presentazione | [Quarta review in PowerPoint](reviews/review-iterazione-4.pptx) | Copertina e sei schede GR01 con note per quattro minuti di esposizione. Seguono due minuti per le domande. |
| Dimostrazione | [Scaletta degli otto minuti](reviews/scaletta-demo-4.md) e [guida al coordinamento](reviews/demo-coordinamento.md) | La registrazione è in preparazione. I docenti potranno vederla nei Materiali del Team. La review non prevede una demo dal vivo. |
| Software | [Codice sottoposto alla prova di avvio](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/tree/87a3a481fa452ff97599b0fa0d29822a19039b58) e [README](../README.md#avvio-locale) | La prova riguarda la revisione `87a3a48`. Il tag della review è da fissare. |
| Elaborato | [Documento di progetto 0.15](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/1ee8c926602f75652663014044f8d957be42b3a4/docs/Documentazione_SAD_2026.pdf) | La [PR #438](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/438) contiene la nuova versione e le figure dell’appendice D3. |
| Backlog | [Project del gruppo](https://github.com/orgs/Pinguini-alla-Fragola/projects/2) e [issue](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues) | Le schede distinguono il primo MVP dagli incrementi successivi. |

Il 16 dicembre abbiamo verificato sul clone pulito i due esiti del primo MVP e confrontato i report di test con lo stesso codice. Il [bug #731](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/731) riguarda la visibilità dell’ora a fuoco sui piccoli schermi. La [#732](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/732) raccoglie verifiche manuali in backlog, fuori dallo Sprint 4.

## Evidenze per il questionario

| Domande | Scheda | Contenuto |
| --- | --- | --- |
| 8–27 | [Completezza funzionale](verifica-finale/completezza-funzionale.md) | Percorso MVP, aree, storie, PR, prove e limiti. |
| 28–32 | [Scenari di qualità](verifica-finale/scenari-qualita.md) | 11/11 superati, inclusi i 3 della [simulazione interna su smartphone](verifica-finale/qs-04.md). [QS-01A](verifica-finale/qs-01a.md), [QS-02B](verifica-finale/qs-02b.md) e [QS-8C](verifica-finale/qs-17.md) richiedono le correzioni della [PR #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/733). |
| 33–45 | [Architettura](verifica-finale/verifica-architettura.md) | Confronto tra le viste e il software, diagrammi di supporto e decisioni. |
| 46–49 | [Avvio da clone pulito](verifica-finale/avvio-clone-pulito.md) | Ambiente, configurazione, controlli sui servizi e prova del percorso. |
| 50–55 | [Test e copertura](verifica-finale/risultati-test.md) | Perimetro dei test Java e JavaScript, CI, prove end-to-end, difetti e rischi. |
| 56–60 | [Attività su GitHub](verifica-finale/statistiche-github.md) | Consuntivo di progetto, dettaglio dello Sprint 4 e correzione tracciata dal difetto al collaudo. |

## Percorsi di lettura

- Per ripercorrere il progetto partire dai [requisiti](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/1ee8c926602f75652663014044f8d957be42b3a4/docs/requirements/README.md), dal [registro dei chiarimenti](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/1ee8c926602f75652663014044f8d957be42b3a4/docs/requirements/open-questions.md) e dagli [scenari di qualità](quality-scenarios/README.md).
- Per discutere l’architettura aprire le [viste tecniche](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/1ee8c926602f75652663014044f8d957be42b3a4/docs/architecture/README.md#diagrammi), la [matrice dei dati](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/1ee8c926602f75652663014044f8d957be42b3a4/docs/architecture/proprieta-dati.md) e il [registro delle decisioni](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/1ee8c926602f75652663014044f8d957be42b3a4/docs/adr/README.md).
- Per controllare le prove consultare i [verbali di architettura](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/1ee8c926602f75652663014044f8d957be42b3a4/docs/quality-scenarios/verifiche-architettura.md), il [collaudo passkey](collaudo-passkey.md) e le [esecuzioni della CI](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions). I verbali di carico e ripristino del 7 dicembre riguardano il monolite di quella data.
- Le [presentazioni delle iterazioni](reviews/README.md) e l’[indice generale](README.md) documentano l’evoluzione di PICUS.
