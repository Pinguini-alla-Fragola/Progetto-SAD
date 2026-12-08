import { avviaPagina } from './pagina.js';
import { collegaMenuLaterale } from './menu-laterale.js';
import { avviaDettaglioRichiesta } from './dettaglio-richiesta.js';
import { collegaTutteLeScelte } from './scelte.js';
import { avviaPratica } from './pratica.js';
import { collegaMenuAltro } from './menu-altro.js';
import { seguiPagina } from './pagina-aggiornata.js';

/** Le proposte di appuntamento si caricano solo dove la pagina le mostra: al Banco e all'erogatore assegnato. */
function avviaProposteAppuntamento() {
    const sezione = document.getElementById('proposte-appuntamento');
    if (!sezione) return undefined;
    return import('./proposte-appuntamento.js')
        .then(({ collegaProposte }) => collegaProposte(sezione, document.getElementById('contenuto').dataset.richiestaId));
}

/** La pagina segue la sua richiesta: stato, contatti e proposte cambiati la ricaricano (#441). */
function seguiRichiesta() {
    const id = document.getElementById('contenuto')?.dataset.richiestaId;
    if (id) seguiPagina('richieste', id);
}

void avviaPagina(collegaMenuLaterale, () => collegaMenuAltro(), avviaDettaglioRichiesta, collegaTutteLeScelte, avviaPratica,
    avviaProposteAppuntamento, seguiRichiesta);
