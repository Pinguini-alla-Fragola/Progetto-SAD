-- Stato in cui si trovava la richiesta quando è stata annullata: la pagina della pratica chiusa mostra fin dove
-- era arrivata. Per gli annullamenti precedenti a questa colonna il dato non è ricostruibile e resta vuoto.
alter table richieste add column stato_prima_annullamento varchar(20);
alter table richieste add constraint richieste_stato_prima_annullamento_chk check (
    stato_prima_annullamento is null
    or (stato = 'ANNULLATA'
        and stato_prima_annullamento in ('CREATA', 'PRESA_IN_CARICO', 'IN_PROGRAMMAZIONE', 'CONFERMATA', 'RIFIUTATA')));
