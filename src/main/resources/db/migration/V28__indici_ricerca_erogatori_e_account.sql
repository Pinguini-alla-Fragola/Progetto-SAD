-- Indici per le letture piu' frequenti delle aree riservate.

-- La ricerca dei comuni limitrofi filtra su entrambi i lati dell'adiacenza:
-- comune_a e' gia' coperto dal vincolo unique (comune_a, comune_b).
create index catalogo_adiacenze_comune_b_idx on catalogo_adiacenze (comune_b);

-- Elenco account del Banco e rubriche filtrate per ruolo e stato.
create index utenze_account_ruolo_stato_idx on utenze_account (ruolo, stato);

-- Ricerca degli erogatori compatibili per comune del profilo.
create index utenze_profili_opt_comune_idx on utenze_profili_opt (comune_codice);
create index utenze_profili_operatore_comune_idx on utenze_profili_operatore (comune_codice);
