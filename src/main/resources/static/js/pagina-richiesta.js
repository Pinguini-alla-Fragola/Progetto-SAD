import { avviaPagina } from './pagina.js';
import { collegaMenuLaterale } from './menu-laterale.js';
import { avviaDettaglioRichiesta } from './dettaglio-richiesta.js';
import { collegaTutteLeScelte } from './scelte.js';
import { avviaPratica } from './pratica.js';

avviaPagina(collegaMenuLaterale, avviaDettaglioRichiesta, collegaTutteLeScelte, avviaPratica);
