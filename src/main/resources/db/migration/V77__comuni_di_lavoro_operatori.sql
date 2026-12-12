-- Comuni in cui un operatore lavora oltre a quello scelto dal Banco: li indica l'operatore nel profilo.
create table utenze_operatori_comuni (
    account_id uuid not null references utenze_profili_operatore (account_id),
    comune_codice varchar(50) not null references catalogo_comuni (codice),
    primary key (account_id, comune_codice)
);

-- Ricerca degli erogatori compatibili per comune: come utenze_profili_operatore_comune_idx (V28).
create index utenze_operatori_comuni_comune_idx on utenze_operatori_comuni (comune_codice);
