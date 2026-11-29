:- module(hechos,[cargar/3, puerta/5, persona/3, evento/2, referencia/2, tiempo/2]).
:- use_module(library(http/json)).
:- use_module(library(csv)).
:- use_module(library(date)).
cargar(Json,Dir,base(J,Ps,Ds)) :-
 setup_call_cleanup(open(Json,read,S,[encoding(utf8)]),json_read_dict(S,J),close(S)),
 J.ok == true, J.version_formato == 1,
 directory_file_path(Dir,'personal.csv',P), directory_file_path(Dir,'estacion.csv',D),
 csv_read_file(P,[_|Ps],[functor(personal),convert(false),encoding(utf8)]),
 csv_read_file(D,[_|Ds],[functor(estacion),convert(false),encoding(utf8)]).
persona(base(_,Ps,_),Id,Acc) :- member(personal(I,_,_,A),Ps), atom_string(I,Id), atomic_list_concat(L,' ',A), maplist(atom_string,L,Acc).
puerta(base(_,_,Ds),P,A,B,L) :- member(estacion(X,Y,Z,W),Ds), maplist(atom_string,[X,Y,Z,W],[P,A,B,L]).
evento(base(J,_,_),E) :- member(E,J.linea_tiempo).
referencia(E,_{fuente:E.fuente,registro:E.registro,id:E.id}).
tiempo(S,T) :- string(S), parse_time(S,iso_8601,T).
