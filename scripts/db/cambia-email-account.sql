-- Cambio tracciato dell'email di un account, per risolvere i conflitti segnalati da preflight-utenze.sql.
-- Richiede psql: i valori arrivano come variabili, per esempio
--   psql -v ON_ERROR_STOP=1 -v account_id=<account_id> -v nuova_email=<nuovo indirizzo>
-- Tutto avviene in una transazione: se un controllo fallisce non cambia nulla.
-- L'account conserva identificativo, ruolo, stato e ogni riga che lo richiama.

begin;

select set_config('picus.account_id', :'account_id', true),
       set_config('picus.nuova_email', :'nuova_email', true);

do $$
declare
    v_id uuid := current_setting('picus.account_id')::uuid;
    v_digitato text := btrim(current_setting('picus.nuova_email'), E' \t\n\r\f\x0B');
    v_email text;
    v_chiocciola integer;
    v_punto integer;
    v_account record;
    v_attivazione bigint := 0;
    v_recupero bigint := 0;
begin
    -- Stesso ordine dell'applicazione: prima l'account, poi i suoi link.
    select id, email, ruolo, stato into v_account from utenze_account where id = v_id for update;
    if not found then
        raise exception 'Account % non trovato.', v_id;
    end if;
    -- Solo ASCII: così minuscole e lunghezza coincidono con FormatoEmail.chiave dell'applicazione.
    if v_digitato ~ '[^\x01-\x7F]' then
        raise exception 'Il nuovo indirizzo contiene caratteri non ASCII: lo script accetta solo indirizzi ASCII (docs/altro/aggiornamento-database.md).';
    end if;
    v_email := lower(v_digitato);
    -- Stessa forma di base di FormatoEmail.haFormatoBase, che recupero password e reinvio del link richiedono:
    -- al massimo 254 caratteri, una sola chiocciola non iniziale, un punto interno al dominio, nessuno spazio
    -- né carattere di controllo.
    v_chiocciola := strpos(v_email, '@');
    v_punto := strpos(substr(v_email, v_chiocciola + 2), '.');
    if length(v_email) > 254 or v_chiocciola < 2 or strpos(substr(v_email, v_chiocciola + 1), '@') > 0
            or v_punto = 0 or v_chiocciola + 1 + v_punto >= length(v_email) or v_email ~ '[^!-~]' then
        raise exception 'Il nuovo indirizzo non ha la forma accettata da PICUS: una sola @, un punto nel dominio, niente spazi, al massimo 254 caratteri.';
    end if;
    if lower(v_account.email) = v_email then
        raise exception 'Il nuovo indirizzo coincide con quello attuale dell''account %.', v_id;
    end if;
    lock table utenze_account in share row exclusive mode;
    if exists (select 1 from utenze_account where id <> v_id and lower(email) = v_email) then
        raise exception 'Il nuovo indirizzo è già usato da un altro account: sceglierne un altro.';
    end if;

    update utenze_account set email = v_email where id = v_id;

    -- Le sessioni aperte con il vecchio indirizzo si chiudono alla richiesta successiva (V34).
    if exists (select 1 from information_schema.columns
               where table_schema = current_schema() and table_name = 'utenze_account'
                 and column_name = 'versione_credenziali') then
        update utenze_account set versione_credenziali = versione_credenziali + 1 where id = v_id;
    end if;

    -- I link già inviati al vecchio indirizzo non devono più funzionare.
    if to_regclass('utenze_token_attivazione') is not null then
        update utenze_token_attivazione set usato_il = now() where account_id = v_id and usato_il is null;
        get diagnostics v_attivazione = row_count;
    end if;
    if to_regclass('utenze_token_recupero_password') is not null then
        update utenze_token_recupero_password set usato_il = now() where account_id = v_id and usato_il is null;
        get diagnostics v_recupero = row_count;
    end if;

    raise notice 'Account % (%, %): indirizzo cambiato, link chiusi: % di attivazione, % di recupero password.',
        v_id, v_account.ruolo, v_account.stato, v_attivazione, v_recupero;
    if v_account.stato = 'IN_ATTESA_DI_ATTIVAZIONE' then
        raise notice 'Account % in attesa di attivazione: dopo l''aggiornamento il Banco usa "Reinvia invito" e il nuovo link arriva al nuovo indirizzo.',
            v_id;
    end if;
end
$$;

commit;
