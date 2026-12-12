-- Contatore «Richieste» del Banco: conta le richieste arrivate dopo l'ultima volta che l'account ha aperto la Coda,
-- non tutte quelle ancora da prendere in carico, che sono lavoro comune e restano visibili nella Coda.
create table richieste_aperture_coda (
    account_id uuid primary key references utenze_account (id) on delete cascade,
    aperta_il timestamp with time zone not null
);
