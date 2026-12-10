import { avviaPagina } from './pagina.js';
import { collegaMenuLaterale } from './menu-laterale.js';
import { collegaMenuAltro } from './menu-altro.js';
import { avviaDisponibilita } from './disponibilita.js';

void avviaPagina(collegaMenuLaterale, () => collegaMenuAltro(), avviaDisponibilita);
