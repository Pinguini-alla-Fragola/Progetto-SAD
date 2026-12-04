-- L'email identifica l'account senza distinguere maiuscole e minuscole (#25): il vincolo unique sulla colonna
-- lasciava registrare Mario@x.it accanto a mario@x.it, e il login, che cerca per lower(email), trovava due
-- account e rispondeva con un errore. Se esistono già due varianti dello stesso indirizzo la migrazione si
-- ferma prima di qualsiasi modifica: gli account si individuano con scripts/db/preflight-utenze.sql e si
-- correggono come descritto in docs/aggiornamento-database.md. Il messaggio non riporta gli indirizzi.
do $$
declare
    indirizzi integer;
begin
    select count(*) into indirizzi
    from (select 1 from utenze_account group by lower(email) having count(*) > 1) doppi;
    if indirizzi > 0 then
        raise exception 'Preflight PICUS V43: più account con lo stesso indirizzo email scritto con maiuscole diverse '
            '(indirizzi coinvolti: %). '
            'Eseguire scripts/db/preflight-utenze.sql e seguire la procedura in docs/aggiornamento-database.md '
            'prima di ripetere l''upgrade. Nessun account è stato modificato.', indirizzi;
    end if;
end
$$;

update utenze_account set email = lower(email) where email <> lower(email);

-- Stesso nome del vincolo che sostituisce: il codice riconosce dal nome l'email già registrata.
alter table utenze_account drop constraint utenze_account_email_key;
create unique index utenze_account_email_key on utenze_account (lower(email));
