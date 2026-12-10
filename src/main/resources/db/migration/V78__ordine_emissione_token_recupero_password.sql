-- Il recupero password ordina i link come l'attivazione (V22_1): con un numero di emissione per account e non più
-- con il timestamp spostato di un microsecondo. La sostituzione dopo la consegna confronta questo numero.
alter table utenze_token_recupero_password add column ordine_emissione bigint;

-- L'ID rende deterministico l'ordine dei soli link pregressi con lo stesso istante.
update utenze_token_recupero_password as token
   set ordine_emissione = pregressi.ordine
  from (
      select id, row_number() over (partition by account_id order by creato_il, id) as ordine
        from utenze_token_recupero_password
  ) as pregressi
 where token.id = pregressi.id;

alter table utenze_token_recupero_password alter column ordine_emissione set not null;
alter table utenze_token_recupero_password
    add constraint utenze_token_recupero_password_ordine_uk unique (account_id, ordine_emissione);
