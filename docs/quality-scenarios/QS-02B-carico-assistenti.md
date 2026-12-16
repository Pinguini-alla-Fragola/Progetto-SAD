# QS-02B Tempi di risposta con gli assistenti AI attivi

**Attributo di qualità** · Performance

**Priorità proposta** · P2

**Motivazione.** Durante il picco trimestrale, il Banco deve poter continuare a consultare le richieste entro i tempi previsti da [QS-02A](QS-02A-picco-trimestrale.md), anche quando più assistenti AI sono attivi.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Dieci assistenti AI collegati agli account del Banco, delle OPT e degli operatori. | Gli assistenti consultano contemporaneamente richieste, riepiloghi e appuntamenti, fino a superare i limiti consentiti. | Picco trimestrale simulato con 50 sessioni attive, 450 OPT, 2.000 richieste e 100 operatori. | L’elenco delle richieste del Banco e le funzioni di consultazione degli assistenti. | PICUS mantiene disponibile l’elenco e invita gli assistenti che superano i limiti a riprovare più tardi. | Almeno il **95% delle consultazioni accettate** riceve risposta entro **1 secondo**. Restano rispettate le soglie di QS-02A, con **zero errori** dovuti al carico aggiuntivo. |

## Approccio di verifica

Ripetere la prova di QS-02A con e senza assistenti attivi, mantenendo le stesse condizioni. Dopo 2 minuti di preparazione, misurare i tempi di risposta per 15 minuti, distinguendo le consultazioni accettate da quelle rinviate.

| Caso | Esito atteso |
| --- | --- |
| Il Banco consulta le richieste mentre gli assistenti sono attivi. | L’elenco è consultabile entro 2 secondi in almeno il 95% dei casi. |
| Gli assistenti effettuano consultazioni entro i limiti consentiti. | Almeno il 95% delle consultazioni accettate riceve risposta entro 1 secondo. |
| Un account supera 60 consultazioni al minuto o 4 contemporanee. | PICUS invita l’assistente a riprovare più tardi. |
| Gli assistenti superano complessivamente 20 consultazioni contemporanee. | PICUS limita le consultazioni in eccesso senza interrompere il lavoro del Banco. |
