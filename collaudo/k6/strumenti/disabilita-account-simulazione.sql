-- Riporta gli operatori della simulazione com'erano: password solo a operatore-demo-01..03.
-- Le OPT NON si toccano: dalla PR #695 tutte le 450 OPT sintetiche hanno la password per scelta della demo, e il
-- seed non la reimposta (fixture 'simulazione-campania-orari-v1' gia' registrata), quindi toglierla le renderebbe
-- inaccessibili in modo permanente.
-- Le sessioni gia' aperte restano valide fino alla scadenza (30 minuti di inattivita').
begin;
create temporary table k6_estesi on commit drop as
select id from utenze_account
where email ~ '^operatore-demo-[0-9]{2}@example\.invalid$'
  and email !~ '^operatore-demo-0[1-3]@';
update utenze_account set password_hash = null where id in (select id from k6_estesi);
delete from picus_demo.account_di_prova where account_id in (select id from k6_estesi);
commit;
