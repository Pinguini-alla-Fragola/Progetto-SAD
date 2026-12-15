-- Riporta gli operatori modificati dalla singola prova k6 allo stato precedente.
-- Preserva credenziali personalizzate e registrazioni preesistenti in picus_demo.account_di_prova.
-- Le OPT NON si toccano: dalla PR #695 tutte le 450 OPT sintetiche hanno la password per scelta della demo, e il
-- seed non la reimposta (fixture 'simulazione-campania-orari-v1' gia' registrata), quindi toglierla le renderebbe
-- inaccessibili in modo permanente.
-- Le sessioni gia' aperte restano valide fino alla scadenza (30 minuti di inattivita').
begin;

-- Se una versione precedente ha creato la tabella con account_id bigint (tipo errato: utenze_account.id è uuid),
-- la si ricrea solo se è vuota. Con righe presenti ci si ferma, per non perdere ripristini pendenti.
do $$
begin
    if exists (
        select 1 from information_schema.columns
        where table_schema = 'picus_demo' and table_name = 'k6_modifiche_account'
          and column_name = 'account_id' and data_type <> 'uuid'
    ) then
        if exists (select 1 from picus_demo.k6_modifiche_account) then
            raise exception 'picus_demo.k6_modifiche_account ha account_id di tipo errato e contiene righe: verificare a mano prima di procedere.';
        end if;
        drop table picus_demo.k6_modifiche_account;
        raise notice 'k6_modifiche_account ricreata con account_id uuid (era vuota).';
    end if;
end $$;

create table if not exists picus_demo.k6_modifiche_account (
                                                               run_id text not null,
                                                               account_id uuid not null,
                                                               email text not null,
                                                               password_impostata boolean not null default true,
                                                               password_hash_precedente text,
                                                               password_hash_impostato text,
                                                               account_di_prova_creato boolean not null,
                                                               stato text not null default 'preparato'
                                                               check (stato in ('preparato', 'ripristinato', 'conflitto')),
    dettaglio_conflitto text,
    preparato_il timestamptz not null default now(),
    ripristinato_il timestamptz,
    primary key (run_id, account_id)
    );

alter table picus_demo.k6_modifiche_account
    add column if not exists password_impostata boolean not null default true,
    add column if not exists password_hash_precedente text;

alter table picus_demo.k6_modifiche_account
    alter column password_hash_impostato drop not null;

do $$
declare
v_run_id text := nullif(current_setting('k6.run_id', true), '');
    v_run_attivi integer;
    v_mod picus_demo.k6_modifiche_account%rowtype;
    v_account record;
    v_esiste_in_prova boolean;
    v_account_trovato boolean;
    v_conflitto text;
    v_ripristinati integer := 0;
    v_conflitti integer := 0;
begin
    if v_run_id is null then
select count(distinct run_id), max(run_id)
into v_run_attivi, v_run_id
from picus_demo.k6_modifiche_account
where stato = 'preparato';

if v_run_attivi = 0 then
            raise notice 'Nessuna modifica pendente da ripristinare (nessuna prova attiva o pulizia gia'' eseguita).';
            return;
        elsif v_run_attivi > 1 then
            raise exception 'Rilevate % prove non ripulite: impostare k6.run_id per limitare il ripristino alla singola prova.', v_run_attivi;
end if;
end if;

for v_mod in
select *
from picus_demo.k6_modifiche_account
where run_id = v_run_id
  and stato = 'preparato'
order by account_id
    for update
    loop
select u.id, u.email, u.password_hash
into v_account
from utenze_account u
where u.id = v_mod.account_id
    for update;
v_account_trovato := found;

select exists (
    select 1
    from picus_demo.account_di_prova ap
    where ap.account_id = v_mod.account_id
)
into v_esiste_in_prova;

v_conflitto := null;

        if not v_account_trovato then
            v_conflitto := 'account rimosso da utenze_account durante la prova';
        elsif v_account.email is distinct from v_mod.email then
            v_conflitto := format('email modificata da %L a %L', v_mod.email, v_account.email);
        elsif v_mod.password_impostata
          and v_account.password_hash is distinct from v_mod.password_hash_impostato then
            v_conflitto := 'password_hash modificato esternamente dopo la preparazione';
        elsif not v_mod.password_impostata
          and v_account.password_hash is distinct from v_mod.password_hash_precedente then
            v_conflitto := 'password_hash preesistente modificato esternamente durante la prova';
        elsif v_mod.account_di_prova_creato and not v_esiste_in_prova then
            v_conflitto := 'registrazione in picus_demo.account_di_prova introdotta dalla suite rimossa esternamente';
        elsif not v_mod.account_di_prova_creato and not v_esiste_in_prova then
            v_conflitto := 'registrazione preesistente in picus_demo.account_di_prova rimossa esternamente';
end if;

        if v_conflitto is not null then
update picus_demo.k6_modifiche_account
set stato = 'conflitto',
    dettaglio_conflitto = v_conflitto,
    ripristinato_il = now()
where run_id = v_mod.run_id
  and account_id = v_mod.account_id;

v_conflitti := v_conflitti + 1;
            raise warning 'Conflitto su run_id=%, account_id=% (%): % — dati non sovrascritti.',
                v_mod.run_id, v_mod.account_id, v_mod.email, v_conflitto;
continue;
end if;

        if v_mod.password_impostata then
update utenze_account
set password_hash = null
where id = v_mod.account_id
  and password_hash is not distinct from v_mod.password_hash_impostato;
end if;

        if v_mod.account_di_prova_creato then
delete from picus_demo.account_di_prova
where account_id = v_mod.account_id;
end if;

update picus_demo.k6_modifiche_account
set stato = 'ripristinato',
    ripristinato_il = now()
where run_id = v_mod.run_id
  and account_id = v_mod.account_id;

v_ripristinati := v_ripristinati + 1;
end loop;

    raise notice 'Pulizia completata per run_id=%: % ripristinati, % conflitti.',
        v_run_id, v_ripristinati, v_conflitti;
end $$;

commit;
