:- use_module(hechos).
:- use_module(reglas).
:- use_module(library(http/json)).
:- use_module(library(time)).
:- initialization(main,main).
main(Args) :- set_stream(user_input,encoding(utf8)),set_stream(user_output,encoding(utf8)),
 catch((Args=[Json,Dir], cargar(Json,Dir,B), json_read_dict(user_input,Q), call_with_time_limit(5,resolver(B,Q,R)) -> true ; throw(error(entrada_invalida,_))), E, (message_to_string(E,M),R=_{estado:desconocido,justificacion:M,evidencia:[],datos:_{}})),
 json_write_dict(user_output,R,[width(0)]),nl.
