-- Le OPT non pubblicano più fasce di disponibilità delle misure offerte: data e ora si concordano con le proposte di
-- appuntamento (#398). La tabella di V49 si elimina con il suo indice; gli accordi confermati non la riferivano.
drop table if exists catalogo_fasce_offerta;
