-- DA ESEGUIRE SUL SERVER DELLA DEMO (solo demo, mai in esercizio), dopo demo_coordinamento.py --dati-fittizi.
-- Dalla PR #695 le 450 OPT hanno gia' la password; gli operatori da 04 a 60 no. Qui la si estende a tutti,
-- copiando l'hash degli account demo (stessa PICUS_DEMO_PASSWORD) e registrando solo le modifiche effettive
-- della singola prova per il ripristino sicuro tramite disabilita-account-simulazione.sql.
--   docker compose -p picus-demo-coordinamento exec -T picus-db psql -U picus -d picus -v ON_ERROR_STOP=1 < strumenti/abilita-account-simulazione.sql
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

create index if not exists idx_k6_modifiche_account_stato
    on picus_demo.k6_modifiche_account (stato, preparato_il desc);

do $$
declare
v_run_id text := coalesce(
        nullif(current_setting('k6.run_id', true), ''),
        'k6-' || to_char(clock_timestamp(), 'YYYYMMDD"T"HH24MISS.US')
    );
    v_hash_opt text;
    v_hash_operatore text;
    v_hash_target text;
    v_rec record;
    v_password_impostata boolean;
    v_account_di_prova_creato boolean;
    v_modificati integer := 0;
begin
select password_hash into v_hash_opt
from utenze_account
where email = 'opt-a@picus.test';

select password_hash into v_hash_operatore
from utenze_account
where email = 'operatore@picus.test';

if v_hash_operatore is null then
        raise exception 'Account di riferimento operatore@picus.test assente o privo di password_hash.';
end if;

for v_rec in
select a.id, a.email, a.ruolo, a.password_hash
from utenze_account a
where a.stato = 'ATTIVO'
  and (
    (a.ruolo = 'OPT' and a.email ~ '^opt-mappa-[0-9]{3}@example\.invalid$')
        or (a.ruolo = 'OPERATORE' and a.email ~ '^operatore-demo-[0-9]{2}@example\.invalid$')
    )
  and not exists (
    select 1
    from picus_demo.k6_modifiche_account m
    where m.account_id = a.id
      and m.stato = 'preparato'
)
order by a.id
    for update of a
    loop
        v_password_impostata := false;
v_account_di_prova_creato := false;
        v_hash_target := v_rec.password_hash;

        if v_rec.password_hash is null then
            v_hash_target := case v_rec.ruolo
                when 'OPT' then v_hash_opt
                else v_hash_operatore
end;

            if v_hash_target is null then
                raise exception 'Hash di riferimento mancante per ruolo=% (account=%).', v_rec.ruolo, v_rec.email;
end if;

update utenze_account
set password_hash = v_hash_target
where id = v_rec.id;

v_password_impostata := true;
end if;

        if v_hash_target is not null then
            insert into picus_demo.account_di_prova (account_id)
            values (v_rec.id)
            on conflict do nothing;

            v_account_di_prova_creato := found;
end if;

        if v_password_impostata or v_account_di_prova_creato then
            insert into picus_demo.k6_modifiche_account (
                run_id,
                account_id,
                email,
                password_impostata,
                password_hash_precedente,
                password_hash_impostato,
                account_di_prova_creato
            )
            values (
                v_run_id,
                v_rec.id,
                v_rec.email,
                v_password_impostata,
                v_rec.password_hash,
                case when v_password_impostata then v_hash_target else null end,
                v_account_di_prova_creato
            );

            v_modificati := v_modificati + 1;
end if;
end loop;

    raise notice 'Preparazione completata per run_id=% (% account modificati).', v_run_id, v_modificati;
end $$;

select ruolo, count(*) filter (where password_hash is not null) as con_password, count(*) as totale
from utenze_account group by ruolo order by ruolo;

commit;
