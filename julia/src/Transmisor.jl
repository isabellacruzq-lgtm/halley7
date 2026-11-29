module Transmisor
using HTTP, JSON
using ..Almacenamiento
export enviar, reenviar
function enviar(url,d)
 try
  r=HTTP.post(url,["Content-Type"=>"application/json"],JSON.json(d);status_exception=false,retry=false,connect_timeout=2,readtimeout=3)
  r.status in (200,201) || return false
  a=JSON.parse(String(r.body)); get(a,"aceptado",false)===true && get(a,"id",nothing)==d["id"]
 catch e
  e isa InterruptException && rethrow()
  false
 end
end
function reenviar(raiz,url; transporte=enviar, limite=5)
 for ruta in Iterators.take(pendientes(raiz),limite)
  d=JSON.parsefile(ruta)
  transporte(url,d) || return false
  confirmar(raiz,ruta)
 end
 true
end
end
