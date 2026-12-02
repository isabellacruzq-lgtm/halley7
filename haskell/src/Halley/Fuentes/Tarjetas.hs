-- | tarjetas.csv: fecha_hora,tarjeta,puerta,desde,hacia,resultado
module Halley.Fuentes.Tarjetas
  ( analizarTarjeta
  , usoDeTarjeta
  ) where

import Data.Char (isAlphaNum)
import Data.List (intercalate)
import Data.Maybe (isJust)
import Halley.Referencia
import Halley.Texto (dividir, recortar)
import Halley.Tiempo (intervaloExacto, parsearISO)
import Halley.Tipos

analizarTarjeta :: Contexto -> Registro -> Analisis
analizarTarjeta ctx reg = case map recortar (dividir ',' (regCrudo reg)) of
  [fh, tarjeta, puerta, de, hacia, resultado] -> usoDeTarjeta ctx reg fh tarjeta puerta de hacia resultado
  campos ->
    soloProblemas [problema reg Corrupto (describirCorrupto campos)]

-- | Interpreta un uso de tarjeta que ya viene separado en campos.
-- Lo usan tarjetas.csv y también la fuente en vivo (en-vivo.jsonl).
usoDeTarjeta :: Contexto -> Registro -> String -> String -> String -> String -> String -> String -> Analisis
usoDeTarjeta ctx reg fh tarjeta puerta de hacia resultado =
  case parsearISO fh of
    Nothing ->
      soloProblemas [problema reg FormatoHora ("Fecha/hora inválida '" ++ fh ++ "'; no se puede ubicar en la línea de tiempo")]
    Just instante -> conCampos instante tarjeta puerta de hacia resultado
  where
    est = ctxEstacion ctx

    conCampos instante tarjeta codPuerta de hacia resultado =
      case buscarPuerta est codPuerta of
        Nothing -> soloProblemas [problema reg Otro ("La puerta '" ++ codPuerta ++ "' no existe en estacion.csv")]
        Just pta ->
          let persona = buscarPersona est tarjeta
              evento = (eventoBase reg UsoTarjeta (intervaloExacto instante))
                { evPersona = perTarjeta <$> persona
                , evIdentidad = Confirmada <$ persona
                , evTarjeta = Just tarjeta
                , evPuerta = Just codPuerta
                , evModulo = Just de
                , evModuloDestino = Just hacia
                , evResultado = Just resultado
                , evDetalle = describir persona tarjeta codPuerta de hacia resultado
                }
          in Analisis [evento] (revisar pta persona tarjeta de hacia resultado) [] []

    -- Reglas de consistencia de cada uso de tarjeta con la referencia.
    -- Ninguna descarta el registro: se usa, pero queda la constancia.
    revisar pta persona tarjeta de hacia resultado = concat
      [ [ usado Otro ("La tarjeta '" ++ tarjeta ++ "' no está en personal.csv: identidad desconocida")
        | not (isJust persona) ]
      , [ usado Contradictorio ("La puerta " ++ ptaCodigo pta ++ " no tiene lector, no debería registrar usos de tarjeta")
        | not (ptaLector pta) ]
      , [ usado Contradictorio ("La puerta " ++ ptaCodigo pta ++ " une " ++ ptaModulo1 pta ++ " y " ++ ptaModulo2 pta
                                 ++ ", no " ++ de ++ " y " ++ hacia)
        | not (puertaConecta pta de hacia) ]
      , [ usado Otro ("Resultado desconocido '" ++ resultado ++ "' (se esperaba OK o DENEGADO)")
        | resultado `notElem` ["OK", "DENEGADO"] ]
      , [ usado Contradictorio ("La puerta abrió (OK) pero " ++ tarjeta ++ " no tiene acceso a " ++ ptaCodigo pta ++ " según personal.csv")
        | Just p <- [persona], resultado == "OK", not (tieneAcceso p (ptaCodigo pta)) ]
      , [ usado Contradictorio ("Acceso DENEGADO pero " ++ tarjeta ++ " sí tiene acceso a " ++ ptaCodigo pta ++ " según personal.csv")
        | Just p <- [persona], resultado == "DENEGADO", tieneAcceso p (ptaCodigo pta) ]
      ]

    usado motivo detalle = Problema (refDe reg) motivo detalle Nothing True

    describir persona tarjeta pta de hacia resultado =
      maybe tarjeta (\p -> tarjeta ++ " (" ++ perNombre p ++ ")") persona
      ++ (if resultado == "OK" then " abrió " else " intentó abrir ")
      ++ pta ++ ": " ++ de ++ " -> " ++ hacia
      ++ (if resultado == "OK" then "" else " [" ++ resultado ++ "]")

-- | Explica qué se puede leer de una línea dañada, campo por campo,
-- sin inventar lo que falta.
describirCorrupto :: [String] -> String
describirCorrupto campos =
  "Línea dañada: tiene " ++ show (length campos) ++ " campos de 6. Lo legible: "
  ++ intercalate "; " (zipWith describir nombres (campos ++ repeat ""))
  where
    nombres = ["fecha_hora", "tarjeta", "puerta", "desde", "hacia", "resultado"]
    describir nombre valor
      | null valor = nombre ++ " = (falta)"
      | all (\c -> isAlphaNum c || c `elem` "-:T") valor = nombre ++ " = " ++ valor
      | otherwise = nombre ++ " = " ++ valor ++ " (ilegible)"
