-- Tema e aspetto dell'interfaccia separati: il tema sceglie i colori (Pinguini alla Fragola o Banco Alimentare della
-- Campania), l'aspetto se l'interfaccia è chiara, scura o automatica. La colonna tema di V53 conteneva l'aspetto:
-- diventa aspetto, con il vincolo sulla forma del codice, e DISPOSITIVO prende il nuovo nome AUTOMATICO. La nuova
-- colonna tema parte dai colori di sempre per ogni account. Gli elenchi restano solo negli enum TemaInterfaccia e
-- AspettoInterfaccia; un codice non più previsto si legge come il predefinito.
alter table utenze_account rename column tema to aspetto;
alter table utenze_account rename constraint ck_utenze_account_tema to ck_utenze_account_aspetto;

update utenze_account set aspetto = 'AUTOMATICO' where aspetto = 'DISPOSITIVO';

alter table utenze_account
    add column tema varchar(32) not null default 'PINGUINI_ALLA_FRAGOLA',
    add constraint ck_utenze_account_tema check (tema ~ '^[A-Z][A-Z_]*$');
