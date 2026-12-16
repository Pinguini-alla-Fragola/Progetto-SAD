# PICUS · Quarta review del 17 dicembre 2026

**GR01 · Pinguini Alla Fragola · Software Architecture Design**

Una famiglia può presentarsi martedì dopo le 16. L’organizzazione che la segue ha l’agenda piena e chiede aiuto al Banco. Con PICUS il Banco cerca una sede disponibile, concorda l’orario e comunica l’esito a chi ha aperto la pratica.

La [scaletta della demo](reviews/scaletta-demo-4.md) segue questo caso fino alla conferma delle 16:30. Il [verbale delle prove via API](verifica-finale/avvio-clone-pulito.md) documenta anche il secondo esito possibile, il rifiuto motivato quando nessun erogatore è disponibile.

## Come consultare il progetto

- [Avvio con Docker Compose](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/087c7a70512a317f2e7e6ff9578592922b244df7/README.md#avvio-locale) e [dati per la dimostrazione](reviews/demo-coordinamento.md)
- [Documento di progetto 0.16](Documentazione_SAD_2026.pdf) e [indice della documentazione](README.md)
- [Backlog di GR01](https://github.com/orgs/Pinguini-alla-Fragola/projects/2) e [storico delle review](reviews/README.md)

## Risultati e prove

| Tema | Riscontro |
| --- | --- |
| [Funzionalità](verifica-finale/completezza-funzionale.md) | Le sei storie del primo MVP coprono quattro aree. La scheda distingue le cinque aree sviluppate in seguito. |
| [Scenari di qualità](verifica-finale/scenari-qualita.md) | La review presenta cinque prove di sicurezza e tre di usabilità. Altre tre riguardano gli assistenti AI. |
| [Architettura](verifica-finale/verifica-architettura.md) | Le viste descrivono i moduli, le comunicazioni tra componenti e la distribuzione dei servizi. |
| [Test e copertura](verifica-finale/risultati-test.md) | Il confronto tra i report spiega quali risultati si applicano al codice integrato. |
| [Lavoro su GitHub](verifica-finale/statistiche-github.md) | Il consuntivo distingue il piano iniziale delle quattro iterazioni dal lavoro aggiunto nello Sprint 4. |

## Versioni e materiali della review

Il [merge della #438](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/087c7a70512a317f2e7e6ff9578592922b244df7) identifica la documentazione pubblicata il 16 dicembre. La [#733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/733) è stata chiusa senza merge. Due degli otto scenari delle slide raggiungono la soglia nella versione provata su quel ramo.

Il tag della review è ancora da definire. Restano da pubblicare sul repository la presentazione consegnata e il video della dimostrazione.
