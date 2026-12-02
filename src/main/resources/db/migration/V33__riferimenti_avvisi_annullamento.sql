-- Misura e comune della richiesta annullata restano nell'avviso: la ricerca li trova anche
-- quando il dettaglio della richiesta non è ancora stato letto.
alter table comunicazioni_avvisi_operativi add column nome_misura varchar(255);
alter table comunicazioni_avvisi_operativi add column comune_codice varchar(50);

update comunicazioni_avvisi_operativi
set nome_misura = (
        select m.nome
        from richieste r
        join catalogo_misure m on m.id = r.misura_id
        where r.id = comunicazioni_avvisi_operativi.richiesta_id),
    comune_codice = (
        select r.comune_codice
        from richieste r
        where r.id = comunicazioni_avvisi_operativi.richiesta_id)
where tipo = 'RICHIESTA_ANNULLATA';
