-- | Tipos de datos del componente de integración (C1).
--
-- Todo el resultado de la integración se describe con estos tipos
-- algebraicos; las funciones de los demás módulos los transforman sin
-- efectos secundarios.
module Halley.Tipos
  ( Fuente (..)
  , codigoFuente
  , archivoFuente
  , Registro (..)
  , Ref
  , refDe
  , Contexto (..)
  , Confianza (..)
  , TipoEvento (..)
  , codigoTipoEvento
  , Evento (..)
  , eventoBase
  , Motivo (..)
  , codigoMotivo
  , Problema (..)
  , problema
  , AliasPersona (..)
  , AliasModulo (..)
  , Analisis (..)
  , soloEventos
  , soloProblemas
  ) where

import Halley.Referencia (Estacion)
import Halley.Tiempo (Fecha, Intervalo)

-- | Las seis fuentes de evidencia del caso, más las lecturas en vivo del simulador (EnVivo).
data Fuente = Tarjetas | Radio | Energia | Presencia | Temperatura | Bitacora | EnVivo
  deriving (Eq, Ord, Show, Enum, Bounded)

codigoFuente :: Fuente -> String
codigoFuente f = case f of
  Tarjetas    -> "tarjetas"
  Radio       -> "radio"
  Energia     -> "energia"
  Presencia   -> "presencia"
  Temperatura -> "temperatura"
  Bitacora    -> "bitacora"
  EnVivo      -> "en_vivo"

archivoFuente :: Fuente -> String
archivoFuente f = case f of
  Tarjetas    -> "tarjetas.csv"
  Radio       -> "radio.txt"
  Energia     -> "energia.json"
  Presencia   -> "presencia.csv"
  Temperatura -> "temperatura.csv"
  Bitacora    -> "bitacora.txt"
  EnVivo      -> "en-vivo.jsonl"

-- | Un registro tal como llegó: una línea de CSV, un mensaje de radio,
-- una entrada de la bitácora o un elemento de "registros" en energia.json.
-- 'regCrudo' NUNCA se modifica.
data Registro = Registro
  { regFuente :: Fuente
  , regNumero :: Int      -- ^ posición dentro del archivo (1, 2, 3...)
  , regCrudo  :: String
  } deriving (Eq, Show)

-- | Referencia a un registro: (fuente, número).
type Ref = (Fuente, Int)

refDe :: Registro -> Ref
refDe r = (regFuente r, regNumero r)

-- | Lo que todas las fuentes necesitan conocer para interpretarse.
data Contexto = Contexto
  { ctxEstacion :: Estacion
  , ctxFecha    :: Fecha   -- ^ fecha del caso (para horas sin fecha)
  } deriving (Show)

-- | Qué tan segura es la identidad asignada a un evento.
data Confianza = Confirmada | Probable | Incierta
  deriving (Eq, Show)

data TipoEvento
  = UsoTarjeta
  | MensajeRadio
  | LecturaConsumo
  | CorteEnergia
  | EnergiaRestablecida
  | ConteoPresencia
  | PresenciaSinDatos
  | LecturaTemperatura
  | EntradaBitacora
  | TarjetaReportadaPerdida
  deriving (Eq, Ord, Show, Enum, Bounded)

codigoTipoEvento :: TipoEvento -> String
codigoTipoEvento t = case t of
  UsoTarjeta              -> "TARJETA"
  MensajeRadio            -> "RADIO"
  LecturaConsumo          -> "CONSUMO_ENERGIA"
  CorteEnergia            -> "CORTE_ENERGIA"
  EnergiaRestablecida     -> "ENERGIA_RESTABLECIDA"
  ConteoPresencia         -> "PRESENCIA"
  PresenciaSinDatos       -> "PRESENCIA_SIN_DATOS"
  LecturaTemperatura      -> "TEMPERATURA"
  EntradaBitacora         -> "BITACORA"
  TarjetaReportadaPerdida -> "TARJETA_REPORTADA_PERDIDA"

-- | Un hecho de la línea de tiempo, con una sola noción de hora (UTC)
-- y una sola noción de identidad (la tarjeta de personal.csv).
data Evento = Evento
  { evOrigen        :: Ref
  , evTipo          :: TipoEvento
  , evIntervalo     :: Intervalo
  , evPersona       :: Maybe String     -- ^ identidad: tarjeta de personal.csv
  , evIdentidad     :: Maybe Confianza
  , evTarjeta       :: Maybe String     -- ^ tarjeta física usada (puede no ser de quien la usó)
  , evModulo        :: Maybe String
  , evModuloDestino :: Maybe String
  , evPuerta        :: Maybe String
  , evResultado     :: Maybe String
  , evValor         :: Maybe Double
  , evDetalle       :: String
  , evMenciona      :: [String]         -- ^ personas nombradas en el texto
  } deriving (Eq, Show)

eventoBase :: Registro -> TipoEvento -> Intervalo -> Evento
eventoBase reg tipo intervalo =
  Evento (refDe reg) tipo intervalo Nothing Nothing Nothing Nothing Nothing Nothing Nothing Nothing "" []

-- | Motivos de problema. Coinciden con el ENUM de registro_invalido en MySQL.
data Motivo = Corrupto | Duplicado | Contradictorio | Alias | FormatoHora | Incompleto | Otro
  deriving (Eq, Ord, Show, Enum, Bounded)

codigoMotivo :: Motivo -> String
codigoMotivo m = case m of
  Corrupto       -> "CORRUPTO"
  Duplicado      -> "DUPLICADO"
  Contradictorio -> "CONTRADICTORIO"
  Alias          -> "ALIAS"
  FormatoHora    -> "FORMATO_HORA"
  Incompleto     -> "INCOMPLETO"
  Otro           -> "OTRO"

-- | Constancia de un problema. El registro original no se toca: aquí se
-- dice qué pasa con él y si se usó (normalizado) o se dejó fuera.
data Problema = Problema
  { prRegistro    :: Ref
  , prMotivo      :: Motivo
  , prDetalle     :: String
  , prRelacionado :: Maybe Ref   -- ^ registro con el que choca o del que es copia
  , prSeUso       :: Bool        -- ^ True = el registro sí entra a la línea de tiempo
  } deriving (Eq, Show)

-- | Problema de un registro que NO se usa en la línea de tiempo.
problema :: Registro -> Motivo -> String -> Problema
problema reg motivo detalle = Problema (refDe reg) motivo detalle Nothing False

data AliasPersona = AliasPersona
  { apAlias     :: String
  , apPersona   :: String
  , apOrigen    :: Ref
  , apConfianza :: Confianza
  , apNota      :: String
  } deriving (Eq, Show)

data AliasModulo = AliasModulo
  { amAlias  :: String
  , amModulo :: String
  , amOrigen :: Ref
  , amNota   :: String
  } deriving (Eq, Show)

-- | Resultado parcial de analizar uno o varios registros.
-- Es un monoide: los resultados de todas las fuentes se juntan con (<>).
data Analisis = Analisis
  { anEventos      :: [Evento]
  , anProblemas    :: [Problema]
  , anAliasPersona :: [AliasPersona]
  , anAliasModulo  :: [AliasModulo]
  } deriving (Eq, Show)

instance Semigroup Analisis where
  Analisis a b c d <> Analisis a' b' c' d' = Analisis (a ++ a') (b ++ b') (c ++ c') (d ++ d')

instance Monoid Analisis where
  mempty = Analisis [] [] [] []

soloEventos :: [Evento] -> Analisis
soloEventos es = mempty { anEventos = es }

soloProblemas :: [Problema] -> Analisis
soloProblemas ps = mempty { anProblemas = ps }
