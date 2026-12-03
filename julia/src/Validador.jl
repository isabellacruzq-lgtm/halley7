module Validador
using ..Generador, Dates, UUIDs
export valida
function valida(d)
 try
  UUID(d["id"]); d["origen"]=="SIMULADA_EN_VIVO" || return false
  endswith(d["fecha_hora"],"Z") || return false
  DateTime(chop(d["fecha_hora"]), dateformat"yyyy-mm-ddTHH:MM:SS.sss")
  t=d["tipo"]
  if t=="tarjeta"
   return d["tarjeta"] in PERSONAS && d["resultado"] in ("OK","DENEGADO") && any(p->p[1]==d["puerta"] && ((p[2],p[3])==(d["modulo"],d["modulo_destino"]) || (p[3],p[2])==(d["modulo"],d["modulo_destino"])),PUERTAS)
  end
  d["modulo"] in MODULOS || return false
  v=d["valor"]
  t=="presencia" && return v isa Integer && !(v isa Bool) && 0<=v<=6
  t=="temperatura" && return v isa Real && !(v isa Bool) && isfinite(v) && -100<=v<=60 && d["unidad"]=="C"
  false
 catch
  false
 end
end
end
