# QS-01H · Isolamento dei dati tra account degli assistenti AI

Questo collaudo aggiuntivo è esterno agli [otto scenari della review](scenari-qualita.md). La [scheda QS-01H](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/087c7a70512a317f2e7e6ff9578592922b244df7/docs/quality-scenarios/QS-01H-isolamento-assistenti.md) richiede zero dati di altre OPT e il blocco dell’accesso alla prima chiamata dopo il cambio di password o la revoca dell’account.

## Risultati del 16 dicembre 2026

Su [87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/87a3a481fa452ff97599b0fa0d29822a19039b58) i messaggi di errore permettevano di distinguere una pratica altrui da una inesistente. Abbiamo ripetuto la prova su una copia isolata di quella versione con i tre file del modulo assistenti modificati nella [PR #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/733). La correzione ha superato la prova locale. La PR è stata chiusa senza integrazione in `main`.

| Controllo sull’assistente della OPT A | Risultato con la correzione |
| --- | --- |
| Consulta una pratica della OPT B e una inesistente | Stesso errore, senza dati o identificativi. Il registro conserva i due motivi del diniego. |
| Usa una credenziale destinata a un altro servizio | HTTP 401 senza dati. Il collegamento resta valido per il servizio corretto. |
| La OPT A cambia password | HTTP 401 alla prima chiamata successiva. Il collegamento si chiude. |
| Il Banco revoca l’account della OPT A | HTTP 401 alla prima chiamata successiva. Il collegamento si chiude. |

## Confronto delle due esecuzioni

| Casi superati | Prima | Con la correzione |
| --- | --- | --- |
| Quattro classi, 55 casi del progetto e 2 controlli locali | 56/57 | 57/57 |
| Ripetizione dei quattro controlli principali | 3/4 | 4/4 |

I quattro controlli ripetuti rientrano nei 57. Abbiamo confrontato i report Surefire delle due esecuzioni con dati sintetici su Windows, Java 25, Spring MockMvc e PostgreSQL 17 in Testcontainers.

Sul [commit completo af531d1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/af531d126ce364dd7e85202e4d657174d3a9d6ba) abbiamo rieseguito anche il [test del servizio](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/test/java/it/unina/picus/agenti/interno/applicazione/StrumentiAssistentiTest.java#L142-L162) e la [verifica di integrazione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/test/java/it/unina/picus/agenti/web/StrumentiLetturaPostgresTest.java#L350-L380). Le selezioni si sovrappongono e restano separate dal [totale della CI](risultati-test.md).
