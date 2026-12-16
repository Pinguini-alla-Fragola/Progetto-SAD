# QS-8B Conferma delle azioni preparate dagli assistenti AI

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Un assistente può fraintendere una richiesta. Per questo la persona controlla e conferma l’azione prima che PICUS la esegua. L’unica eccezione è segnare le notifiche come lette. Luogo e preferenze di un appuntamento si completano nel sito.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un assistente AI con il permesso di scrittura. | L’assistente prepara un’azione consentita al ruolo del Banco, della OPT o dell’operatore. | PICUS è operativo. Il ruolo e l’assistente sono abilitati. | Gli strumenti di azione, la chat, la notifica «Da confermare». | PICUS verifica i permessi e chiede conferma in chat o nel sito. Le proposte di appuntamento si confermano sempre nel sito. Un rifiuto annulla l’azione e viene restituito l’esito. | Per le azioni soggette a conferma, **zero esecuzioni senza il consenso del titolare**. Conferma valida **una sola volta**, entro **10 minuti dalla preparazione**, con lo stesso account, ruolo e collegamento attivi. Luogo e preferenze restano in PICUS. Ogni conferma o annullamento lascia un esito nel registro. |

## Approccio di verifica

Viene collegato un assistente per ruolo ed esegue le diverse azioni.

| Caso | Esito atteso |
| --- | --- |
| L’assistente segna le notifiche come lette. | L’operazione avviene subito, senza conferma. |
| L’assistente prepara un’azione. | PICUS chiede conferma in chat o sul sito. La pratica resta invariata. |
| L’utente conferma o rifiuta l’azione. | PICUS esegue o annulla l’azione e ne registra l’esito. |
| La conferma viene ripetuta, alterata o effettuata da un altro account. | PICUS blocca l’operazione. |
| Sono trascorsi 10 minuti oppure l’assistente o il ruolo è stato disattivato. | L’azione non può più essere confermata. |
| L’assistente propone un appuntamento. | L’utente completa e conferma la proposta sul sito. Luogo e preferenze restano in PICUS. |
| L’assistente dispone del solo permesso di lettura. | PICUS impedisce la preparazione dell’azione. |
| L’account ha già 20 azioni in attesa. | PICUS impedisce la preparazione di nuove azioni. |
