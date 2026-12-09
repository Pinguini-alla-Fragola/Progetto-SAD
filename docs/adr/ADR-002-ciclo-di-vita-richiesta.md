# ADR-002: Un solo stato per la richiesta e il suo appuntamento

- **Stato** Accettata
- **Data** 2026-11-07
- **Responsabile** @salvatoredc04
- **Riferimenti** [#76](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/76) · [#29](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/29) · [#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48) · [#49](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49) · [#51](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/51) · [#52](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/52) · [#54](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/54) · [Regole per richiesta e accordo](../requirements/regole-funzionali.md#richiesta-e-accordo) · [Regole per annullare](../requirements/regole-funzionali.md#matrice-di-annullamento)

## Problema

Quando un erogatore rifiuta, il Banco può ancora cercarne un altro. Lo stato deve far capire se la ricerca è in corso, se c’è un appuntamento da concordare o se si è arrivati a un esito.

## Decisione

La richiesta nasce **Creata**, passa a **Presa in carico** quando il Banco avvia la ricerca e diventa **In programmazione** quando assegna un erogatore. Il Banco salva insieme l’appuntamento completo e lo stato **Confermata**. Se conclude che manca una soluzione, la pratica diventa **Rifiutata**. Una persona autorizzata può annullarla in qualunque stato. Il motivo è facoltativo solo in **Creata**.

## Conseguenze

Gli utenti vedono un unico stato coerente con i dettagli dell’accordo. I contatti e le risposte hanno uno storico proprio. L’annullamento conserva i dettagli già registrati e chiude la ricerca.

## Attuazione con lo State Pattern

Ogni stato della pratica definisce nel dominio i comandi ammessi. Servizi e viste usano queste regole anche per stabilire le azioni disponibili. Il salvataggio verifica lo stato di partenza, così due comandi concorrenti non possono entrambi completare una transizione dallo stesso stato. Aggiungere una transizione richiede di aggiornare la regola di dominio e le relative prove. [PR #331](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/331)
