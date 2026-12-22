-- Lo storico accetta solo i passaggi di stato previsti dal ciclo di vita (ADR-002), gli stessi che l'applicazione
-- verifica prima di salvare. Con una riga incoerente la migrazione si ferma senza modificare i dati: il controllo
-- da fare prima è in docs/altro/aggiornamento-database.md.
alter table richieste_transizioni add constraint ck_richieste_transizioni_arco check (
    stato_da is null or (stato_da, stato_a) in (
        ('CREATA', 'PRESA_IN_CARICO'), ('CREATA', 'ANNULLATA'),
        ('PRESA_IN_CARICO', 'IN_PROGRAMMAZIONE'), ('PRESA_IN_CARICO', 'RIFIUTATA'), ('PRESA_IN_CARICO', 'ANNULLATA'),
        ('IN_PROGRAMMAZIONE', 'CONFERMATA'), ('IN_PROGRAMMAZIONE', 'RIFIUTATA'), ('IN_PROGRAMMAZIONE', 'ANNULLATA'),
        ('CONFERMATA', 'ANNULLATA'), ('RIFIUTATA', 'ANNULLATA')));
