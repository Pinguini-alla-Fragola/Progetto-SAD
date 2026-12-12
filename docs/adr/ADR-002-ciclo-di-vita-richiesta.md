# ADR-002: Un solo stato per la richiesta e il suo appuntamento

- **Stato** Accettata
- **Data** 2026-11-07, aggiornata il 2026-12-10
- **Responsabile** @salvatoredc04
- **Riferimenti** [#76](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/76) · [#29](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/29) · [#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48) · [#49](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49) · [#51](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/51) · [#52](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/52) · [#54](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/54) · [Regole per richiesta e accordo](../requirements/regole-funzionali.md#richiesta-e-accordo) · [Regole per annullare](../requirements/regole-funzionali.md#matrice-di-annullamento)

## Problema

Quando un erogatore rifiuta, il Banco può ancora cercarne un altro. Lo stato deve far capire se la ricerca è in corso, se c’è un appuntamento da concordare o se si è arrivati a un esito.

## Decisione

La richiesta nasce **Creata**, passa a **Presa in carico** quando il Banco avvia la ricerca e diventa **In programmazione** quando assegna un erogatore. Il Banco salva insieme l’appuntamento completo e lo stato **Confermata**. Se conclude che manca una soluzione, la pratica diventa **Rifiutata**. Una persona autorizzata può annullarla in qualunque stato. Il motivo è facoltativo solo in **Creata**.

### Transizioni ammesse

Ogni stato dichiara i propri successori e i comandi che ammette (`StatoPratica.successori()` e `azioniAmmesse()`):
una transizione che non compare qui è rifiutata prima di scrivere, e lo storico `richieste_transizioni` registra solo
archi di questa tabella.

| Da | A | Comando |
|---|---|---|
| Creata | Presa in carico | Il Banco prende in carico |
| Creata, Presa in carico, In programmazione, Confermata, Rifiutata | Annullata | Annullamento di Banco, OPT titolare o erogatore assegnato |
| In programmazione, Confermata | Annullata | Annullamento automatico alla revoca dell’erogatore assegnato (`annullaPerRevocaErogatore()`) |
| Presa in carico | In programmazione | Il Banco assegna l’erogatore che ha dato disponibilità |
| Presa in carico | Rifiutata | Il Banco rifiuta, solo dopo il diniego di tutte le opzioni compatibili e senza contatti in attesa |
| In programmazione | Confermata | Il Banco conferma l’accordo, con o senza una proposta accettata |
| In programmazione | Rifiutata | Il Banco rifiuta: la trattativa non arriva a un accordo |

```mermaid
stateDiagram-v2
    [*] --> Creata
    Creata --> PresaInCarico: presa in carico
    PresaInCarico --> InProgrammazione: assegnazione
    PresaInCarico --> Rifiutata: rifiuto
    InProgrammazione --> Confermata: conferma dell'accordo
    InProgrammazione --> Rifiutata: rifiuto
    Creata --> Annullata
    PresaInCarico --> Annullata
    InProgrammazione --> Annullata
    Confermata --> Annullata
    Rifiutata --> Annullata
    Annullata --> [*]
```

Durante la ricerca (Presa in carico) le guardie sui contatti stanno nello stato: un contatto in attesa blocca un nuovo
interpello e il rifiuto, il Centro PICUS a distanza si interpella solo dopo il diniego degli erogatori locali. Lo
stesso motivo arriva al browser con `GET /api/richieste/{id}/azioni`, così la pagina mostra il comando disattivato e
la ragione senza ricalcolarla.

Le risposte JSON della richiesta portano `etichettaStato`, `esito` (Confermata, Rifiutata o Annullata) e `tappa`, l’ultima
tappa raggiunta fra Creata (0) e Confermata (3): per una Rifiutata è la ricerca o la programmazione, per una Annullata
quella in cui si trovava. Il titolo della Rifiutata resta «Nessun erogatore disponibile» in entrambi i casi, come
chiarito in [Q-17](../requirements/open-questions.md#q-17-indicazione-del-rifiuto).

### Comandi su una pratica cambiata

Rifiuto, conferma e annullamento accettano l’intestazione facoltativa `If-Match: "STATO"` con lo stato che la pagina
ha mostrato; la conferma accetta anche la `revisione` delle proposte lette. Se intanto la pratica è cambiata il server
risponde 409 con codice `PRATICA_CAMBIATA` e non esegue il comando. Il confronto è forte (RFC 9110, §13.1.1): i tag
deboli `W/"…"` e i tag forti che non sono uno stato non corrispondono mai, quindi il comando vale solo se almeno un
tag forte indica lo stato attuale; un elenco senza corrispondenze lo respinge. Le virgole separano i tag solo fuori
dalle virgolette, `*` vale solo come intestazione intera e un valore malformato, compreso un `*` non quotato dentro un elenco, non
corrisponde a nessuno stato. Ripetere
l’annullamento di una pratica già annullata resta senza effetto. La pagina della pratica legge stato, azioni e
contatti nella stessa transazione `REPEATABLE READ`, così un comando concorrente compare in tutta la pagina o in
nessuna parte.

## Conseguenze

Gli utenti vedono un unico stato coerente con i dettagli dell’accordo. I contatti e le risposte hanno uno storico proprio. L’annullamento conserva i dettagli già registrati e chiude la ricerca.

Ogni transizione è registrata in `richieste_transizioni` con l’istante; l’istante dell’esito sta anche sulla riga della
richiesta (`esito_il`). La revoca di un erogatore annulla le pratiche che gli sono assegnate, anche dopo un riavvio,
tramite la coda `richieste_annullamenti_revoca`. Il Banco può ritirare un contatto in attesa (Q-19). I comportamenti ancora da confermare sono in
[Q-22](../requirements/open-questions.md#q-22-ciclo-di-vita-da-confermare).

## Attuazione con lo State Pattern

Ogni stato della pratica definisce nel dominio i comandi ammessi. Servizi e viste usano queste regole anche per stabilire le azioni disponibili. Il salvataggio verifica lo stato di partenza, così due comandi concorrenti non possono entrambi completare una transizione dallo stesso stato. Aggiungere una transizione richiede di aggiornare la regola di dominio e le relative prove. [PR #331](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/331)
