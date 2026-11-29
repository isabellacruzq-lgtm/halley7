:- begin_tests(c2).
:- use_module(reglas).
base(base(_{linea_tiempo:[]},[personal('IV-07',irene,cargo,'P2')],[estacion('P1','COM','DOR',no),estacion('P2','DOR','LAB-A',si),estacion('P3','LAB-A','COM',si)])).
test(ruta_posible) :- base(B), resolver(B,_{tipo:"recorrido",origen:"COM",destino:"LAB-A",segundos:120},R), assertion(R.estado==verdadero).
test(ruta_imposible) :- base(B), resolver(B,_{tipo:"recorrido",origen:"COM",destino:"LAB-A",segundos:119},R), assertion(R.estado==falso).
test(permiso) :- base(B),resolver(B,_{tipo:"autorizacion",persona:"IV-07",puerta:"P2"},R),assertion(R.estado==verdadero).
test(sin_permiso) :- base(B),resolver(B,_{tipo:"autorizacion",persona:"IV-07",puerta:"P3"},R),assertion(R.estado==falso).
test(sin_evidencia) :- base(B),resolver(B,_{tipo:"ubicacion",persona:"IV-07",modulo:"COM",hora:"2041-06-14T01:30:00Z"},R),assertion(R.estado==desconocido).
test(ciclo) :- base(B),findall(C,ruta(B,"COM","LAB-A",C,_),L),length(L,2).
base_corte(base(_{linea_tiempo:[
 _{id:"C1",fuente:"energia",registro:2,tipo:"CORTE_ENERGIA",modulo:"COM",desde:"2041-06-14T01:40:00Z",hasta:"2041-06-14T01:40:00Z"},
 _{id:"C2",fuente:"energia",registro:3,tipo:"ENERGIA_RESTABLECIDA",modulo:null,desde:"2041-06-14T02:15:00Z",hasta:"2041-06-14T02:15:00Z"}],problemas:[]},[],[estacion('P1','COM','DOR',no)])).
test(corte_activo) :- base_corte(B),resolver(B,_{tipo:"energia",modulo:"COM",hora:"2041-06-14T02:00:00Z"},R),assertion(R.estado==falso),assertion(R.evidencia\=[]).
test(fin_corte) :- base_corte(B),resolver(B,_{tipo:"energia",modulo:"COM",hora:"2041-06-14T02:15:00Z"},R),assertion(R.estado==desconocido).
test(sensor_interrumpido) :- base_corte(B),resolver(B,_{tipo:"sensores",modulo:"COM",desde:"2041-06-14T02:00:00Z",hasta:"2041-06-14T02:01:00Z"},R),assertion(R.estado==desconocido).
:- end_tests(c2).
