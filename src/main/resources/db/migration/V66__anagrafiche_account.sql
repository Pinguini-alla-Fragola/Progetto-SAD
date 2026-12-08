-- Il codice fiscale delle OPT non si chiede più: non compariva nel profilo e nessuna funzione lo usava.
-- Quello degli operatori resta su utenze_profili_operatore.
alter table utenze_profili_opt
    drop column codice_fiscale;

-- Quando e da chi è stato creato un account, per il dettaglio che vede il Banco. Gli account già presenti prendono
-- l'istante del loro primo link di attivazione, emesso alla creazione; chi non ne ha mai avuto uno resta senza data.
-- L'autore non si ricostruisce: resta vuoto per gli account di prima e per quelli nati fuori da un'azione del Banco.
alter table utenze_account
    add column creato_il timestamp with time zone,
    add column creato_da uuid references utenze_account (id) on delete set null;

update utenze_account a
   set creato_il = primo.creato_il
  from (select account_id, min(creato_il) as creato_il
          from utenze_token_attivazione
         group by account_id) primo
 where primo.account_id = a.id;

alter table utenze_account
    alter column creato_il set default now();
