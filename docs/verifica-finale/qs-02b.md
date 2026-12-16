# QS-02B · Dati dell’operatore visibili alla OPT richiedente

**Soglia raggiunta sul [commit af531d1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/af531d126ce364dd7e85202e4d657174d3a9d6ba) della [PR #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/733).** Il dettaglio restituito alla OPT contiene i dati dell’appuntamento e, del referente, soltanto nome, cognome e telefono. L’identificativo dell’account dell’operatore è assente dall’intera risposta, anche nelle letture multiple.

## Che cosa è cambiato

Nella [prima verifica su 87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/411e2d6f149ca6483b63bd9e3ee358ae7cf08457/docs/verifica-finale/qs-02b.md) il valore di `erogatoreAssegnatoId` identificava l’account personale dell’operatore. L’[adattatore HTTP](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/main/java/it/unina/picus/richieste/web/RichiesteController.java#L100-L135) ora verifica chi legge ogni singola pratica. Il Banco conserva l’identificativo, l’assegnatario vede il proprio e la OPT richiedente non riceve quello di terzi. Le funzioni interne continuano a usare l’identificativo per risolvere i nominativi.

## Replica del 16 dicembre 2026

Ambiente demo isolato con Docker Compose 5.6.1, PostgreSQL 17 e migrazioni V96 e V3. Tre sessioni HTTP separate per Banco, operatore e OPT. L’operatore ha compilato la propria scheda sintetica del terzo trimestre 2026, con anagrafica, dati contrattuali, ore e costo. La OPT ha aperto una richiesta M01 a Napoli. Il Banco ha acquisito la disponibilità dell’operatore, lo ha assegnato e ha confermato un appuntamento in presenza con lo stesso operatore come referente.

| Lettura | Risposta e riscontro |
| --- | --- |
| Dettaglio singolo della OPT | HTTP 200. Data, ora, luogo, nome, cognome e telefono corretti. Nessun campo con l’ID dell’operatore e nessun valore riservato della scheda. |
| Dettaglio in blocco della OPT | HTTP 200. L’elemento coincide con il dettaglio singolo. Nessun identificativo dell’operatore. |
| Banco e operatore assegnato | I dati dell’accordo e l’identificativo dell’erogatore corrispondono all’assegnazione. |
| Scheda personale richiesta dalla OPT | HTTP 403, corpo di zero byte. |
| Stessa scheda letta dall’operatore e dal Banco | HTTP 200 in entrambe le sessioni. Trimestre, dati personali, professionali, ore e attività coincidono con l’invio. |

I [test di regressione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/test/java/it/unina/picus/richieste/web/RichiesteControllerTest.java#L589-L633) controllano anche un elenco misto in cui la stessa OPT ha aperto una pratica ed è assegnataria di un’altra. La verifica del perimetro avviene per ciascuna voce, come richiede la [scheda QS-02B](../quality-scenarios/QS-02B-visibilita-dati-operatore.md).
