-- | Convierte el resultado de la integración en el JSON que recibe Java.
-- Formato documentado en haskell/README.md.
module Halley.Salida
  ( resultadoAJson
  , errorAJson
  , versionFormato
  ) where

import Halley.Json
import Halley.Referencia (Estacion (..), Persona (..))
import Halley.Tiempo
import Halley.Tipos
import Halley.Integracion (Resultado (..))
import Text.Printf (printf)

versionFormato :: Int
versionFormato = 1

errorAJson :: String -> Json
errorAJson msg = JObjeto
  [ ("ok", JBool False)
  , ("version_formato", numero versionFormato)
  , ("componente", JTexto "haskell-c1-integracion")
  , ("error", JTexto msg)
  ]

resultadoAJson :: Resultado -> Json
resultadoAJson res = JObjeto
  [ ("ok", JBool True)
  , ("version_formato", numero versionFormato)
  , ("componente", JTexto "haskell-c1-integracion")
  , ("zona_horaria", JTexto "UTC")
  , ("fecha_caso", JTexto (printf "%04d-%02d-%02d" (fAnio f) (fMes f) (fDia f)))
  , ("resumen", resumen)
  , ("registros", JArreglo (map registro (resRegistros res)))
  , ("linea_tiempo", JArreglo (zipWith evento [1 ..] (anEventos an)))
  , ("problemas", JArreglo (map problemaJ (anProblemas an)))
  , ("alias_personas", JArreglo (map aliasP (anAliasPersona an)))
  , ("alias_modulos", JArreglo (map aliasM (anAliasModulo an)))
  ]
  where
    f = resFecha res
    an = resAnalisis res
    nombres = [(perTarjeta p, perNombre p) | p <- estPersonas (resEstacion res)]

    resumen = JObjeto
      [ ("registros", numero (length (resRegistros res)))
      , ("eventos", numero (length (anEventos an)))
      , ("problemas", numero (length (anProblemas an)))
      , ("por_fuente", JArreglo
          [ JObjeto
              [ ("fuente", JTexto (codigoFuente fu))
              , ("archivo", JTexto (archivoFuente fu))
              , ("registros", numero (length [r | r <- resRegistros res, regFuente r == fu]))
              , ("eventos", numero (length [e | e <- anEventos an, fst (evOrigen e) == fu]))
              , ("problemas", numero (length [p | p <- anProblemas an, fst (prRegistro p) == fu]))
              ]
          | fu <- [minBound .. maxBound], fu /= EnVivo || any ((== EnVivo) . regFuente) (resRegistros res) ])
      , ("por_motivo", JObjeto
          [ (codigoMotivo m, numero (length [p | p <- anProblemas an, prMotivo p == m]))
          | m <- [minBound .. maxBound] ])
      ]

    registro r = JObjeto
      [ ("fuente", JTexto (codigoFuente (regFuente r)))
      , ("numero", numero (regNumero r))
      , ("contenido_crudo", JTexto (regCrudo r))
      ]

    evento :: Int -> Evento -> Json
    evento i e = JObjeto
      [ ("id", JTexto (printf "E%03d" i))
      , ("fuente", JTexto (codigoFuente (fst (evOrigen e))))
      , ("registro", numero (snd (evOrigen e)))
      , ("tipo", JTexto (codigoTipoEvento (evTipo e)))
      , ("desde", JTexto (formatearISO (desde (evIntervalo e))))
      , ("hasta", JTexto (formatearISO (hasta (evIntervalo e))))
      , ("precision", JTexto (codigoPrecision (precision (evIntervalo e))))
      , ("persona", texto (evPersona e))
      , ("persona_nombre", texto (evPersona e >>= (`lookup` nombres)))
      , ("identidad", texto (codigoConfianza <$> evIdentidad e))
      , ("tarjeta", texto (evTarjeta e))
      , ("modulo", texto (evModulo e))
      , ("modulo_destino", texto (evModuloDestino e))
      , ("puerta", texto (evPuerta e))
      , ("resultado", texto (evResultado e))
      , ("valor", maybe JNulo JNumero (evValor e))
      , ("detalle", JTexto (evDetalle e))
      , ("menciona", JArreglo (map JTexto (evMenciona e)))
      ]

    problemaJ p = JObjeto
      [ ("fuente", JTexto (codigoFuente (fst (prRegistro p))))
      , ("registro", numero (snd (prRegistro p)))
      , ("motivo", JTexto (codigoMotivo (prMotivo p)))
      , ("detalle", JTexto (prDetalle p))
      , ("relacionado", maybe JNulo ref (prRelacionado p))
      , ("se_uso", JBool (prSeUso p))
      ]

    aliasP a = JObjeto
      [ ("alias", JTexto (apAlias a))
      , ("persona", JTexto (apPersona a))
      , ("fuente", JTexto (codigoFuente (fst (apOrigen a))))
      , ("registro", numero (snd (apOrigen a)))
      , ("confianza", JTexto (codigoConfianza (apConfianza a)))
      , ("nota", JTexto (apNota a))
      ]

    aliasM a = JObjeto
      [ ("alias", JTexto (amAlias a))
      , ("modulo", JTexto (amModulo a))
      , ("fuente", JTexto (codigoFuente (fst (amOrigen a))))
      , ("registro", numero (snd (amOrigen a)))
      , ("nota", JTexto (amNota a))
      ]

    ref (fu, n) = JObjeto [("fuente", JTexto (codigoFuente fu)), ("registro", numero n)]
    texto = maybe JNulo JTexto

numero :: Int -> Json
numero = JNumero . fromIntegral

codigoPrecision :: Precision -> String
codigoPrecision p = case p of
  Exacta      -> "EXACTA"
  AlMinuto    -> "MINUTO"
  Aproximada  -> "APROXIMADA"
  DiaCompleto -> "DIA"

codigoConfianza :: Confianza -> String
codigoConfianza c = case c of
  Confirmada -> "CONFIRMADA"
  Probable   -> "PROBABLE"
  Incierta   -> "INCIERTA"
