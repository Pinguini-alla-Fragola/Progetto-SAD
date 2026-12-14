-- DA ESEGUIRE SUL SERVER DELLA DEMO (solo demo, mai in esercizio), dopo demo_coordinamento.py --dati-fittizi.
-- Dalla PR #695 le 450 OPT hanno gia' la password; gli operatori da 04 a 60 no. Qui la si estende a tutti,
-- copiando l'hash degli account demo (stessa PICUS_DEMO_PASSWORD). Si annulla con disabilita-account-simulazione.sql.
--   docker compose -p picus-demo-coordinamento exec -T picus-db psql -U picus -d picus -v ON_ERROR_STOP=1 < strumenti/abilita-account-simulazione.sql
begin;
update utenze_account a set password_hash = b.password_hash
from utenze_account b
where b.email = case a.ruolo when 'OPT' then 'opt-a@picus.test' else 'operatore@picus.test' end
  and a.password_hash is null and a.stato = 'ATTIVO'
  and ((a.ruolo = 'OPT' and a.email ~ '^opt-mappa-[0-9]{3}@example\.invalid$')
    or (a.ruolo = 'OPERATORE' and a.email ~ '^operatore-demo-[0-9]{2}@example\.invalid$'));
insert into picus_demo.account_di_prova (account_id)
select id from utenze_account
where password_hash is not null and email ~ '^(opt-mappa-[0-9]{3}|operatore-demo-[0-9]{2})@example\.invalid$'
on conflict do nothing;
select ruolo, count(*) filter (where password_hash is not null) as con_password, count(*) as totale
from utenze_account group by ruolo order by ruolo;
commit;
