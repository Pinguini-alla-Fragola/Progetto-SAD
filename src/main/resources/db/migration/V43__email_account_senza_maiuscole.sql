-- L'email identifica l'account senza distinguere maiuscole e minuscole (#25): il vincolo unique sulla colonna
-- lasciava registrare Mario@x.it accanto a mario@x.it, e il login, che cerca per lower(email), trovava due
-- account e rispondeva con un errore. Se esistono già due varianti dello stesso indirizzo la migrazione si
-- ferma: quale account tenere va deciso a mano.
do $$
begin
    if exists (select 1 from utenze_account group by lower(email) having count(*) > 1) then
        raise exception 'utenze_account: indirizzi email che differiscono solo per maiuscole e minuscole';
    end if;
end
$$;

update utenze_account set email = lower(email) where email <> lower(email);

-- Stesso nome del vincolo che sostituisce: il codice riconosce dal nome l'email già registrata.
alter table utenze_account drop constraint utenze_account_email_key;
create unique index utenze_account_email_key on utenze_account (lower(email));
