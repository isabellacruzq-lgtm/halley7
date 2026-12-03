-- | JSON mínimo hecho a mano: un tipo algebraico, un parser con
-- combinadores y un codificador. Se usa para leer energia.json y para
-- escribir el resultado que recibe Java.
module Halley.Json
  ( Json (..)
  , parsearJson
  , codificar
  , campo
  , comoTexto
  , comoNumero
  , comoArreglo
  , comoObjeto
  , elementosCrudos
  ) where

import Control.Applicative (Alternative (..))
import Data.Char (chr, isDigit, isHexDigit, isSpace, ord)
import Data.List (intercalate, isPrefixOf)
import Numeric (readHex, showHex)

data Json
  = JNulo
  | JBool Bool
  | JNumero Double
  | JTexto String
  | JArreglo [Json]
  | JObjeto [(String, Json)]
  deriving (Eq, Show)

-- ---------------------------------------------------------------------
-- Parser con combinadores (Functor / Applicative / Monad / Alternative)
-- ---------------------------------------------------------------------

newtype Parser a = Parser { correr :: String -> Either String (a, String) }

instance Functor Parser where
  fmap f (Parser p) = Parser $ \s -> fmap (\(a, r) -> (f a, r)) (p s)

instance Applicative Parser where
  pure x = Parser $ \s -> Right (x, s)
  Parser pf <*> Parser pa = Parser $ \s -> do
    (f, r1) <- pf s
    (a, r2) <- pa r1
    pure (f a, r2)

instance Monad Parser where
  Parser p >>= k = Parser $ \s -> do
    (a, r) <- p s
    correr (k a) r

instance Alternative Parser where
  empty = Parser $ \_ -> Left "sin alternativa"
  Parser p <|> Parser q = Parser $ \s -> either (const (q s)) Right (p s)

fallar :: String -> Parser a
fallar msg = Parser $ \s -> Left (msg ++ " cerca de: " ++ show (take 25 s))

siguiente :: Parser Char
siguiente = Parser $ \s -> case s of
  (c : r) -> Right (c, r)
  []      -> Left "fin inesperado del texto"

satisface :: String -> (Char -> Bool) -> Parser Char
satisface que ok = do
  c <- siguiente
  if ok c then pure c else fallar ("se esperaba " ++ que)

caracter :: Char -> Parser Char
caracter c = satisface (show c) (== c)

palabra :: String -> Parser String
palabra p = Parser $ \s ->
  if p `isPrefixOf` s then Right (p, drop (length p) s) else Left ("se esperaba " ++ p)

espacios :: Parser ()
espacios = Parser $ \s -> Right ((), dropWhile isSpace s)

simbolo :: Char -> Parser Char
simbolo c = caracter c <* espacios

separadoPor :: Parser a -> Parser b -> Parser [a]
separadoPor p sep = ((:) <$> p <*> many (sep *> p)) <|> pure []

valor :: Parser Json
valor = (objeto <|> arreglo <|> (JTexto <$> texto) <|> numero <|> literal) <* espacios

literal :: Parser Json
literal =
      (JBool True <$ palabra "true")
  <|> (JBool False <$ palabra "false")
  <|> (JNulo <$ palabra "null")

objeto :: Parser Json
objeto = JObjeto <$> (simbolo '{' *> separadoPor par (simbolo ',') <* simbolo '}')
  where
    par = (,) <$> (texto <* espacios <* simbolo ':') <*> valor

arreglo :: Parser Json
arreglo = JArreglo <$> (simbolo '[' *> separadoPor valor (simbolo ',') <* simbolo ']')

texto :: Parser String
texto = caracter '"' *> many letra <* caracter '"'
  where
    letra = escape <|> satisface "un carácter" (\c -> c /= '"' && c /= '\\')
    escape = caracter '\\' *> (siguiente >>= traducir)
    traducir c = case c of
      '"'  -> pure '"'
      '\\' -> pure '\\'
      '/'  -> pure '/'
      'b'  -> pure '\b'
      'f'  -> pure '\f'
      'n'  -> pure '\n'
      'r'  -> pure '\r'
      't'  -> pure '\t'
      'u'  -> do
        hex <- sequence (replicate 4 (satisface "hexadecimal" isHexDigit))
        pure (chr (fst (head (readHex hex))))
      _ -> fallar "escape desconocido"

numero :: Parser Json
numero = do
  signo <- (pure <$> caracter '-') <|> pure ""
  entero <- some (satisface "dígito" isDigit)
  decimales <- ((:) <$> caracter '.' <*> some (satisface "dígito" isDigit)) <|> pure ""
  expo <- exponente <|> pure ""
  pure (JNumero (read (signo ++ entero ++ (if null decimales then "" else decimales) ++ expo)))
  where
    exponente = do
      e <- satisface "e" (`elem` "eE")
      s <- (pure <$> satisface "signo" (`elem` "+-")) <|> pure ""
      ds <- some (satisface "dígito" isDigit)
      pure (e : s ++ ds)

-- | Lee un documento JSON completo.
parsearJson :: String -> Either String Json
parsearJson s = case correr (espacios *> valor) s of
  Right (v, "")    -> Right v
  Right (_, resto) -> Left ("texto sobrante después del JSON: " ++ show (take 25 resto))
  Left e           -> Left e

-- ---------------------------------------------------------------------
-- Acceso a valores
-- ---------------------------------------------------------------------

campo :: String -> Json -> Maybe Json
campo k (JObjeto pares) = lookup k pares
campo _ _ = Nothing

comoTexto :: Json -> Maybe String
comoTexto (JTexto t) = Just t
comoTexto _ = Nothing

comoNumero :: Json -> Maybe Double
comoNumero (JNumero n) = Just n
comoNumero _ = Nothing

comoArreglo :: Json -> Maybe [Json]
comoArreglo (JArreglo xs) = Just xs
comoArreglo _ = Nothing

comoObjeto :: Json -> Maybe [(String, Json)]
comoObjeto (JObjeto ps) = Just ps
comoObjeto _ = Nothing

-- | Devuelve el texto ORIGINAL de cada elemento del arreglo que está bajo
-- la clave indicada, sin interpretarlo. Así cada registro de energia.json
-- se conserva exactamente como llegó (con su sangría rara incluida).
--
-- Recorre el texto llevando la cuenta de llaves/corchetes y de si está
-- dentro de una cadena. Supone que la clave aparece una sola vez.
elementosCrudos :: String -> String -> Maybe [String]
elementosCrudos clave doc = do
  despuesClave <- buscar ('"' : clave ++ "\"") doc
  case dropWhile isSpace despuesClave of
    ':' : r1 -> case dropWhile isSpace r1 of
      '[' : r2 -> trocear r2
      _        -> Nothing
    _ -> Nothing
  where
    buscar _ [] = Nothing
    buscar p s@(_ : r)
      | p `isPrefixOf` s = Just (drop (length p) s)
      | otherwise = buscar p r

    -- trocear: separa elementos al nivel 0 hasta el ']' que cierra
    trocear = ir (0 :: Int) False False "" []
    ir _ _ _ _ _ [] = Nothing
    ir prof enCadena escapado actual hechos (c : r)
      | enCadena = ir prof (not (c == '"' && not escapado)) (c == '\\' && not escapado) (c : actual) hechos r
      | c == '"' = ir prof True False (c : actual) hechos r
      | c `elem` "{[" = ir (prof + 1) False False (c : actual) hechos r
      | c == ']' && prof == 0 = Just (reverse (cerrar actual hechos))
      | c `elem` "}]" = ir (prof - 1) False False (c : actual) hechos r
      | c == ',' && prof == 0 = ir prof False False "" (cerrar actual hechos) r
      | otherwise = ir prof False False (c : actual) hechos r
    cerrar actual hechos =
      let t = recortarTodo (reverse actual) in if null t then hechos else t : hechos
    recortarTodo = reverse . dropWhile isSpace . reverse . dropWhile isSpace

-- ---------------------------------------------------------------------
-- Codificación (con sangría para que sea legible)
-- ---------------------------------------------------------------------

codificar :: Json -> String
codificar = ir 0
  where
    ir :: Int -> Json -> String
    ir _ JNulo = "null"
    ir _ (JBool b) = if b then "true" else "false"
    ir _ (JNumero n) = mostrarNumero n
    ir _ (JTexto t) = escapar t
    ir _ (JArreglo []) = "[]"
    ir n (JArreglo xs)
      | all esSimple xs = "[" ++ intercalate ", " (map (ir n) xs) ++ "]"
      | otherwise = "[\n" ++ intercalate ",\n" [sangria (n + 1) ++ ir (n + 1) x | x <- xs] ++ "\n" ++ sangria n ++ "]"
    ir _ (JObjeto []) = "{}"
    ir n (JObjeto ps) =
      "{\n" ++ intercalate ",\n" [sangria (n + 1) ++ escapar k ++ ": " ++ ir (n + 1) v | (k, v) <- ps] ++ "\n" ++ sangria n ++ "}"
    sangria n = replicate (2 * n) ' '
    esSimple v = case v of
      JArreglo _ -> False
      JObjeto _  -> False
      _          -> True

mostrarNumero :: Double -> String
mostrarNumero n
  | n == fromInteger r = show r
  | otherwise = show n
  where
    r = round n :: Integer

escapar :: String -> String
escapar t = "\"" ++ concatMap uno t ++ "\""
  where
    uno c = case c of
      '"'  -> "\\\""
      '\\' -> "\\\\"
      '\n' -> "\\n"
      '\r' -> "\\r"
      '\t' -> "\\t"
      _ | ord c < 0x20 -> "\\u" ++ replicate (4 - length (showHex (ord c) "")) '0' ++ showHex (ord c) ""
        | otherwise -> [c]
