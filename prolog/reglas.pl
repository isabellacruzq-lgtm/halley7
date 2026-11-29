:- module(reglas,[resolver/3,ruta/5]).
:- discontiguous consulta/3.
:- use_module(hechos).
:- use_module(library(lists)).
modulo(B,M) :- puerta(B,_,M,_,_); puerta(B,_,_,M,_).
vecino(B,A,C,P) :- puerta(B,P,A,C,_); puerta(B,P,C,A,_).
ruta(B,A,Z, Camino, Seg) :- camino(B,A,Z,[A],Rev), reverse(Rev,Camino), length(Camino,N), Seg is (N-1)*120.
camino(_,Z,Z,V,V).
camino(B,A,Z,V,R) :- A \== Z, vecino(B,A,C,_), \+ memberchk(C,V), camino(B,C,Z,[C|V],R).
respuesta(E,M,R,D,_{estado:E,justificacion:M,evidencia:R,datos:D}).
resolver(B,Q,R) :- ( once(consulta(B,Q,R)) -> true ; respuesta(desconocido,"Pregunta no reconocida o datos invalidos",[],_{},R)).
consulta(B,Q,R) :- Q.tipo == "recorrido", modulo(B,Q.origen), modulo(B,Q.destino), number(Q.segundos), Q.segundos >= 0,
 findall(S-C,ruta(B,Q.origen,Q.destino,C,S),L), keysort(L,[Min-Cam|_]),
 (Min =< Q.segundos -> E=verdadero ; E=falso),
 respuesta(E,"Viabilidad fisica: 120 segundos por conexion; no demuestra acceso ni presencia",[_{fuente:"estacion.csv",ruta:Cam}],_{ruta:Cam,minimo_segundos:Min},R).
consulta(B,Q,R) :- Q.tipo == "autorizacion", persona(B,Q.persona,A), puerta(B,Q.puerta,_,_,L),
 ( L == "no" -> E=verdadero ; memberchk(Q.puerta,A) -> E=verdadero ; E=falso ),
 respuesta(E,"Permiso nominal, no equivale a apertura efectiva durante un corte",[_{fuente:"personal.csv",tarjeta:Q.persona},_{fuente:"estacion.csv",puerta:Q.puerta}],_{lector:L},R).
% Una tarjeta confirmada y exitosa es un ancla, no prueba permanencia.
ancla(B,P,M,T,E) :- evento(B,E), E.tipo == "TARJETA", E.resultado == "OK", E.identidad == "CONFIRMADA", E.persona == P, M=E.modulo_destino, string(M), E.precision == "EXACTA", tiempo(E.desde,T).
minimo(B,A,Z,S) :- findall(N,ruta(B,A,Z,_,N),Ns), min_list(Ns,S).
% Exclusion fisica desde cualquier ancla confirmada, anterior o posterior.
exclusion(B,P,M,I,F,E) :- ancla(B,P,A,T,E), minimo(B,A,M,S), D is max(abs(I-T),abs(F-T)), S>D.
% Un evento puntual solo respalda una presencia puntual en el destino.
apoyo(B,P,M,I,F,E) :- ancla(B,P,M,T,E), T>=I,T=<F.
refs(L,R) :- maplist(referencia,L,R0), sort(R0,R).
% Contradicciones conservadas por C1, incluyendo el registro relacionado.
problema(B,E,P) :- B=base(J,_,_), get_dict(problemas,J,Ps), member(P,Ps),
 P.motivo == "CONTRADICTORIO", ( (P.fuente==E.fuente,P.registro==E.registro) ;
 is_dict(P.relacionado), P.relacionado.fuente==E.fuente,P.relacionado.registro==E.registro ).
refs_completas(B,Es,Rs) :- refs(Es,R0), findall(P,(member(E,Es),problema(B,E,P)),Ps), append(R0,Ps,R1),sort(R1,Rs).
% El restablecimiento global cierra cada corte; el extremo final es abierto.
corte(B,M,I,F,E,R) :- evento(B,E), E.tipo=="CORTE_ENERGIA", E.modulo==M, tiempo(E.desde,I),
 findall(T-X,(evento(B,X),X.tipo=="ENERGIA_RESTABLECIDA",tiempo(X.desde,T),T>I),Ls),
 (keysort(Ls,[F-R|_]) -> true ; F=1.0Inf,R=E).
solapa(E,I,F) :- tiempo(E.desde,A),tiempo(E.hasta,Z),A=<F,Z>=I.
contexto(B,M,I,F,E) :- corte(B,M,A,Z,C,R), A=<F,Z>I, member(E,[C,R]).
contexto(B,M,I,F,E) :- evento(B,E),solapa(E,I,F),
 (E.tipo=="PRESENCIA",E.modulo==M ; E.tipo=="PRESENCIA_SIN_DATOS").
% Una lectura es puntual con hora incierta, no vigilancia continua.
lectura(B,M,I,F,E) :- evento(B,E), E.tipo=="PRESENCIA", E.modulo==M, solapa(E,I,F).
fiable(B,E) :- tiempo(E.desde,A),tiempo(E.hasta,Z),M=E.modulo,
 \+ (corte(B,M,C,D,_,_),C=<Z,D>A),
 \+ (evento(B,X),X.tipo=="PRESENCIA_SIN_DATOS",solapa(X,A,Z)),
 \+ problema(B,E,_).
% Anclas incompatibles: no se escoge arbitrariamente una versión.
conflicto_anclas(B,P,E) :- ancla(B,P,A,T,E),ancla(B,P,Z,U,X), E.id \== X.id,
 minimo(B,A,Z,S), S>abs(T-U).
% Las anclas próximas justifican candidatos, sin demostrar permanencia.
candidato(B,P,M,I,F,E) :- ancla(B,P,A,T,E),minimo(B,A,M,S),
 D is max(abs(I-T),abs(F-T)), S=<D.

ubicacion(B,P,M,I,F,R) :-
 findall(E,apoyo(B,P,M,I,F,E),As), findall(E,exclusion(B,P,M,I,F,E),Ns),
 findall(E,contexto(B,M,I,F,E),Cs),
 findall(E,candidato(B,P,M,I,F,E),Ks),
 findall(E,(ancla(B,P,_,_,E),problema(B,E,_); conflicto_anclas(B,P,E)),Conf),
 append([As,Ns,Cs,Ks,Conf],Es), refs_completas(B,Es,Rs),
 ( Conf\=[] -> S=desconocido, J="Anclas contradictorias: no se puede afirmar una ubicacion";
   As\=[], Ns==[] -> S=verdadero, J="Ancla de tarjeta confirmada dentro del intervalo";
   As==[], Ns\=[] -> S=falso, J="El desplazamiento minimo excede el tiempo disponible";
   S=desconocido, J="Evidencia insuficiente o contradictoria; no se presume permanencia" ),
 (S==falso -> Pos=false ; Pos=true),
 respuesta(S,J,Rs,_{persona:P,modulo:M,no_descartado:Pos},R).
consulta(B,Q,R) :- Q.tipo == "ubicacion", persona(B,Q.persona,_), tiempo(Q.hora,T),
 ( get_dict(modulo,Q,M) -> modulo(B,M), ubicacion(B,Q.persona,M,T,T,R)
 ; findall(X,modulo(B,X),Xs), sort(Xs,Ms), findall(A,(member(M,Ms),ubicacion(B,Q.persona,M,T,T,A)),L), respuesta(desconocido,"Evaluacion por modulo",[],_{resultados:L},R)).
consulta(B,Q,R) :- Q.tipo == "ocupantes", modulo(B,Q.modulo), tiempo(Q.desde,I), tiempo(Q.hasta,F), I=<F,
 findall(A,(persona(B,P,_),ubicacion(B,P,Q.modulo,I,F,A)),L), respuesta(desconocido,"Evaluacion individual; no es un censo completo",[],_{resultados:L},R).
consulta(B,Q,R) :- Q.tipo == "tarjeta", persona(B,Q.tarjeta,_), tiempo(Q.desde,I), tiempo(Q.hasta,F), I=<F,
 findall(E,(evento(B,E),E.tipo=="TARJETA",E.tarjeta==Q.tarjeta,tiempo(E.desde,T),T>=I,T=<F),Es), refs_completas(B,Es,Rs),
 findall(P,(member(E,Es),E.identidad=="CONFIRMADA",E.resultado=="OK",P=E.persona,string(P)),Ps),sort(Ps,L),
 respuesta(desconocido,"La tarjeta no identifica necesariamente a su portador; solo se listan identidades confirmadas por C1",Rs,_{identidades_confirmadas:L},R).
% Evalua disponibilidad de sensores, no identidad ni ausencia continua.
consulta(B,Q,R) :- Q.tipo == "sensores", modulo(B,Q.modulo), tiempo(Q.desde,I), tiempo(Q.hasta,F), I=<F,
 findall(E,contexto(B,Q.modulo,I,F,E),Es), refs_completas(B,Es,Rs),
 findall(_{id:E.id,personas:E.valor,desde:E.desde,hasta:E.hasta},(lectura(B,Q.modulo,I,F,E),fiable(B,E)),Ls),
 ( (corte(B,Q.modulo,A,Z,_,_),A=<F,Z>I ; evento(B,X),X.tipo=="PRESENCIA_SIN_DATOS",solapa(X,I,F)) ->
 S=desconocido,J="Hay interrupcion de sensores; ausencia de datos no equivale a cero personas" ;
 Ls\=[] -> S=verdadero,J="Existen lecturas utilizables; no identifican personas ni cubren todo el intervalo" ;
 S=desconocido,J="No hay lecturas utilizables" ),
 respuesta(S,J,Rs,_{modulo:Q.modulo,lecturas:Ls},R).
consulta(B,Q,R) :- Q.tipo == "energia", modulo(B,Q.modulo), tiempo(Q.hora,T),
 findall(E,(corte(B,Q.modulo,A,Z,C,D),A=<T,T<Z,member(E,[C,D])),Es),
 (Es\=[] -> S=falso,J="El registro electrico indica corte; se conservan contradicciones de radio" ;
 findall(E,(evento(B,E),E.tipo=="CONSUMO_ENERGIA",E.modulo==Q.modulo,tiempo(E.desde,T),number(E.valor),E.valor>0),Ls),
 (Ls\=[] -> S=verdadero,J="Consumo positivo registrado en ese instante" ; S=desconocido,J="Sin confirmacion puntual del suministro")),
 (Es==[],S==verdadero -> refs_completas(B,Ls,Rs);refs_completas(B,Es,Rs)),
 respuesta(S,J,Rs,_{modulo:Q.modulo},R).
