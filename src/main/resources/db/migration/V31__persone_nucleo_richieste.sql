alter table richieste add column persone_nucleo integer
    check (persone_nucleo is null or (persone_nucleo >= 1 and tipo_destinatario = 'NUCLEO'));
