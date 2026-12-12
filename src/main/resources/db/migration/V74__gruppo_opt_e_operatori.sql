-- Il Banco sceglie i destinatari da un solo elenco di OPT e operatori: un gruppo può contenere entrambi.
-- I quattro tipi di prima restano per le comunicazioni già inviate e per gli invii a un solo tipo.
alter table comunicazioni
    drop constraint comunicazioni_tipo_destinatari_check,
    add constraint ck_comunicazioni_tipo_destinatari check (tipo_destinatari in
        ('TUTTE_LE_OPT', 'GRUPPO_OPT', 'TUTTI_GLI_OPERATORI', 'GRUPPO_OPERATORI', 'GRUPPO_OPT_E_OPERATORI'));
