-- | radio.txt: encabezado con la fecha y mensajes "[HH:MM] Hablante: texto".
module Halley.Fuentes.Radio
  ( fechaRadio
  , esInicioRadio
  , analizarRadio
  ) where

import Data.List (isPrefixOf)
import Halley.Identidad
import Halley.Referencia
import Halley.Texto (recortar)
import Halley.Tiempo
import Halley.Tipos

-- | Busca "dd/mm/aaaa" en el encabezado.
fechaRadio :: String -> Maybe Fecha
fechaRadio cabecera = case [f | Just f <- map parsearDiaMesAnio (words cabecera)] of
  (f : _) -> Just f
  []      -> Nothing

esInicioRadio :: String -> Bool
esInicioRadio = ("[" `isPrefixOf`)

-- | Analiza un mensaje usando la fecha del encabezado.
analizarRadio :: Fecha -> Contexto -> Registro -> Analisis
analizarRadio fecha ctx reg = case regCrudo reg of
  '[' : resto
    | (hora, ']' : despues) <- break (== ']') resto
    , Just (h, m) <- parsearHora ':' hora
    , (hablante, ':' : texto) <- break (== ':') despues
    , not (null (recortar hablante)) ->
        mensaje (intervaloMinuto fecha h m) (recortar hablante) (recortar (map unirLinea texto))
  _ -> soloProblemas [problema reg Corrupto "El mensaje no tiene la forma '[HH:MM] Hablante: texto'"]
  where
    personas = estPersonas (ctxEstacion ctx)
    unirLinea c = if c == '\n' then ' ' else c

    mensaje intervalo hablante texto =
      let base = (eventoBase reg MensajeRadio intervalo)
            { evDetalle = hablante ++ ": " ++ texto }
          conMenciones p e = e { evMenciona = filter (/= perTarjeta p) (mencionados personas texto) }
      in case resolverNombre personas hablante of
        Directa p ->
          soloEventos [conMenciones p base { evPersona = Just (perTarjeta p), evIdentidad = Just Confirmada }]
        PorAlias p confianza nota ->
          Analisis
            [conMenciones p base { evPersona = Just (perTarjeta p), evIdentidad = Just confianza }]
            [Problema (refDe reg) Alias ("Hablante '" ++ hablante ++ "' -> " ++ perTarjeta p ++ ". " ++ nota) Nothing True]
            [AliasPersona hablante (perTarjeta p) (refDe reg) confianza nota]
            []
        Desconocida ->
          Analisis
            [base { evMenciona = mencionados personas texto }]
            [Problema (refDe reg) Otro ("Hablante '" ++ hablante ++ "' desconocido: no coincide con nadie de personal.csv") Nothing True]
            [] []
