# QS-01F Visibilità dei dati agli assistenti AI

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Gli assistenti AI devono ricevere soltanto le informazioni necessarie per svolgere le operazioni richieste, evitando la divulgazione di dati personali e riservati.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un assistente AI collegato al Banco, a una OPT o a un operatore. | L’assistente consulta richieste, appuntamenti, comunicazioni e schede trimestrali. | PICUS è operativo e contiene dati di prova riconoscibili. | Le informazioni accessibili agli assistenti AI. | PICUS restituisce le informazioni necessarie alle consultazioni ed esclude i dati riservati. | **Zero dati identificativi degli utenti**, testi riservati, totali delle ore e costi degli operatori nelle risposte agli assistenti. |

## Approccio di verifica

Collegare un assistente per ogni ruolo e confrontare le informazioni ricevute con quelle presenti in PICUS.

| Caso | Esito atteso |
| --- | --- |
| L’assistente consulta i dati di una OPT o di un operatore. | Della OPT è visibile solo il nome dell’organizzazione. L’operatore è indicato con uno pseudonimo. |
| L’assistente consulta una richiesta o un annullamento. | La descrizione della richiesta e il motivo dell’annullamento restano riservati. |
| L’assistente consulta un appuntamento. | Sono visibili giorno, ora e modalità. Luogo, recapiti e preferenze restano riservati. |
| L’assistente consulta una comunicazione. | Il titolo e il contenuto della comunicazione restano riservati. |
| L’assistente consulta più schede trimestrali. | I dati personali, le ore complessive e i costi degli operatori restano riservati anche con tre o più schede. |
| L’assistente prepara un’azione da confermare in chat. | Il riepilogo non contiene informazioni riservate. |
