-- | Manejo de fechas y horas en UTC, escrito con funciones puras.
--
-- Todas las fuentes se llevan a una sola noción de hora: segundos desde
-- 1970-01-01T00:00:00Z ('Instante'). Cuando una fuente solo da la hora al
-- minuto o de forma aproximada, se usa un 'Intervalo' en vez de un instante.
module Halley.Tiempo
  ( Fecha (..)
  , Instante (..)
  , Precision (..)
  , Intervalo (..)
  , fechaValida
  , instanteDe
  , fechaDe
  , desdeEpoch
  , sumarSegundos
  , formatearISO
  , formatearHora
  , parsearISO
  , parsearHora
  , parsearDiaMes
  , parsearDiaMesAnio
  , intervaloExacto
  , intervaloMinuto
  , intervaloAproximado
  , intervaloDia
  , seSolapan
  ) where

import Halley.Texto (dividir, leerNatural)
import Text.Printf (printf)

data Fecha = Fecha { fAnio :: Int, fMes :: Int, fDia :: Int }
  deriving (Eq, Ord, Show)

-- | Segundos desde 1970-01-01T00:00:00Z.
newtype Instante = Instante Integer
  deriving (Eq, Ord, Show)

-- | Qué tan precisa es la hora que dio la fuente.
data Precision
  = Exacta        -- ^ al segundo (tarjetas, energía, temperatura)
  | AlMinuto      -- ^ solo HH:MM (radio, presencia)
  | Aproximada    -- ^ "01:50 aprox." en la bitácora
  | DiaCompleto   -- ^ solo la fecha, sin hora
  deriving (Eq, Show)

-- | Rango de tiempo en el que ocurrió algo. Si la hora es exacta,
-- desde == hasta.
data Intervalo = Intervalo
  { desde     :: Instante
  , hasta     :: Instante
  , precision :: Precision
  } deriving (Eq, Show)

esBisiesto :: Int -> Bool
esBisiesto a = (a `mod` 4 == 0 && a `mod` 100 /= 0) || a `mod` 400 == 0

diasDelMes :: Int -> Int -> Int
diasDelMes a m
  | m == 2 = if esBisiesto a then 29 else 28
  | m `elem` [4, 6, 9, 11] = 30
  | otherwise = 31

fechaValida :: Fecha -> Bool
fechaValida (Fecha a m d) = m >= 1 && m <= 12 && d >= 1 && d <= diasDelMes a m

-- | Días desde 1970-01-01 (algoritmo civil de Howard Hinnant).
diasDesdeEpoch :: Fecha -> Integer
diasDesdeEpoch (Fecha a m d) = era * 146097 + diaDeEra - 719468
  where
    a' = toInteger (if m <= 2 then a - 1 else a)
    era = a' `div` 400
    anioDeEra = a' - era * 400
    mesDesdeMarzo = toInteger ((m + 9) `mod` 12)
    diaDelAnio = (153 * mesDesdeMarzo + 2) `div` 5 + toInteger d - 1
    diaDeEra = anioDeEra * 365 + anioDeEra `div` 4 - anioDeEra `div` 100 + diaDelAnio

-- | Inversa de 'diasDesdeEpoch'.
fechaDesdeDias :: Integer -> Fecha
fechaDesdeDias dias = Fecha (fromInteger (if mes <= 2 then anio + 1 else anio)) (fromInteger mes) (fromInteger dia)
  where
    z = dias + 719468
    era = z `div` 146097
    diaDeEra = z - era * 146097
    anioDeEra = (diaDeEra - diaDeEra `div` 1460 + diaDeEra `div` 36524 - diaDeEra `div` 146096) `div` 365
    anio = anioDeEra + era * 400
    diaDelAnio = diaDeEra - (365 * anioDeEra + anioDeEra `div` 4 - anioDeEra `div` 100)
    mp = (5 * diaDelAnio + 2) `div` 153
    dia = diaDelAnio - (153 * mp + 2) `div` 5 + 1
    mes = if mp < 10 then mp + 3 else mp - 9

instanteDe :: Fecha -> Int -> Int -> Int -> Instante
instanteDe f h m s =
  Instante (diasDesdeEpoch f * 86400 + toInteger (h * 3600 + m * 60 + s))

fechaDe :: Instante -> Fecha
fechaDe (Instante s) = fechaDesdeDias (s `div` 86400)

desdeEpoch :: Integer -> Instante
desdeEpoch = Instante

sumarSegundos :: Integer -> Instante -> Instante
sumarSegundos n (Instante s) = Instante (s + n)

-- | "2041-06-14T01:30:00Z"
formatearISO :: Instante -> String
formatearISO i = printf "%04d-%02d-%02dT%sZ" a m d (formatearHora i)
  where
    Fecha a m d = fechaDe i

-- | Solo la hora: "01:30:00"
formatearHora :: Instante -> String
formatearHora (Instante s) = printf "%02d:%02d:%02d" h m seg
  where
    delDia = s `mod` 86400
    h = delDia `div` 3600
    m = (delDia `mod` 3600) `div` 60
    seg = delDia `mod` 60

-- | Lee "AAAA-MM-DDTHH:MM:SS" (sin zona: la estación trabaja en UTC).
-- Rechaza cualquier hora o fecha imposible.
parsearISO :: String -> Maybe Instante
parsearISO texto = case break (== 'T') texto of
  (parteFecha, 'T' : parteHora) -> do
    [a, m, d] <- traverse leerNumero (dividir '-' parteFecha)
    [h, mi, s] <- traverse leerNumero (dividir ':' parteHora)
    let f = Fecha a m d
    if length parteFecha == 10 && length parteHora == 8 && fechaValida f && horaValida h mi s
      then Just (instanteDe f h mi s)
      else Nothing
  _ -> Nothing

-- | Lee "HH:MM" o "HH.MM" según el separador indicado.
parsearHora :: Char -> String -> Maybe (Int, Int)
parsearHora sep texto = case dividir sep texto of
  [h, m] | length h == 2 && length m == 2 -> do
    hh <- leerNumero h
    mm <- leerNumero m
    if horaValida hh mm 0 then Just (hh, mm) else Nothing
  _ -> Nothing

-- | Lee "dd/mm".
parsearDiaMes :: String -> Maybe (Int, Int)
parsearDiaMes texto = case dividir '/' texto of
  [d, m] | length d == 2 && length m == 2 -> (,) <$> leerNumero d <*> leerNumero m
  _ -> Nothing

-- | Lee "dd/mm/aaaa".
parsearDiaMesAnio :: String -> Maybe Fecha
parsearDiaMesAnio texto = case dividir '/' texto of
  [d, m, a] | length a == 4 -> do
    f <- Fecha <$> leerNumero a <*> leerNumero m <*> leerNumero d
    if fechaValida f then Just f else Nothing
  _ -> Nothing

horaValida :: Int -> Int -> Int -> Bool
horaValida h m s = h >= 0 && h < 24 && m >= 0 && m < 60 && s >= 0 && s < 60

leerNumero :: String -> Maybe Int
leerNumero = fmap fromInteger . leerNatural

intervaloExacto :: Instante -> Intervalo
intervaloExacto i = Intervalo i i Exacta

-- | Una hora "HH:MM" cubre del segundo 00 al 59 de ese minuto.
intervaloMinuto :: Fecha -> Int -> Int -> Intervalo
intervaloMinuto f h m = Intervalo (instanteDe f h m 0) (instanteDe f h m 59) AlMinuto

-- | "01:50 aprox." se toma como 01:45:00 a 01:55:59 (±5 minutos).
intervaloAproximado :: Fecha -> Int -> Int -> Intervalo
intervaloAproximado f h m = Intervalo (sumarSegundos (-300) base) (sumarSegundos 359 base) Aproximada
  where
    base = instanteDe f h m 0

-- | Solo se conoce el día: de 00:00:00 a 23:59:59.
intervaloDia :: Fecha -> Intervalo
intervaloDia f = Intervalo (instanteDe f 0 0 0) (instanteDe f 23 59 59) DiaCompleto

seSolapan :: Intervalo -> Intervalo -> Bool
seSolapan a b = desde a <= hasta b && desde b <= hasta a
