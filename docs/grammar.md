# lusql grammar reference

## 1. What this page is

This page lists the SQL subset that lusql can PARSE (read and turn into a tree). The parser checks grammar only; it does not check that a table or column exists, that types fit, or that a column name is used twice. Those checks are done later by the analyzer (Phase 7). All syntax errors look like: PROBLEM at position N, where N counts characters from 1.

## 2. How to read the grammar

The grammar is written in a simple EBNF style: words in capitals (SELECT) are keywords, which may be written in any letter case; words in lower case (name, expr) stand for other rules; text in single quotes such as '(' is that exact character; [ x ] means optional; { x } means repeat zero or more times; a bar | means a choice.

## 3. Text rules (the tokenizer)

- Keywords are case-insensitive.
- A name (identifier) starts with a letter a-z or A-Z or an underscore and continues with letters, digits and underscores. Names are ASCII only and keep their case.
- Spaces, tabs, carriage returns and newlines separate tokens and are skipped.
- Positions are 1-based and every character counts one.
- An integer is digits with an optional minus sign directly before the first digit (so -5 is one number). It must fit in a signed 64-bit number, else the error is integer out of range.
- A string is written in single quotes. Two single quotes in a row inside a string mean one single quote (the escape rule: 'it''s' is the text it's). A string may contain spaces, line breaks and keywords. A string that is not closed gives unterminated string at the position of its opening quote.
- TRUE, FALSE and NULL are the literal values.
- The comparison operators are = <> < <= > >= (there is no !=).
- The other symbols are ( ) , ; * and . (a period).
- Any other character, for example # or ! or a minus sign that is not followed by a digit, gives unexpected character 'c' at position N. A non-ASCII letter also gives this error.
- There are no comments.

## 4. Reserved words

| Reserved words |
|---|
| SELECT, FROM, WHERE, INSERT, INTO, VALUES, UPDATE, SET, DELETE, CREATE, TABLE, DROP, ALTER, ADD, COLUMN, IF, EXISTS, AND, OR, NOT, IS, JOIN, INNER, ON, INDEX, USING, AS, TRUE, FALSE, NULL |

These 30 reserved words cannot be used as table or column names. Words that are not in this list are ordinary names, for example order, hash, btree and the type names integer, bigint, text, boolean (so a column may be called text). JOIN, INNER, ON, INDEX, USING and AS are reserved now for later Phases, but no statement uses them yet.

## 5. Statements

```
statement    = ( create_table | drop_table | alter_table | insert | update | delete | select ) [ ';' ]
create_table = CREATE TABLE name '(' column_def { ',' column_def } ')'
column_def   = name type [ NOT NULL ]
type         = INTEGER | BIGINT | TEXT | BOOLEAN
drop_table   = DROP TABLE [ IF EXISTS ] name
alter_table  = ALTER TABLE name ADD COLUMN column_def
insert       = INSERT INTO name [ '(' name { ',' name } ')' ] VALUES row { ',' row }
row          = '(' expr { ',' expr } ')'
update       = UPDATE name SET assignment { ',' assignment } [ WHERE expr ]
assignment   = name '=' expr
delete       = DELETE FROM name [ WHERE expr ]
select       = SELECT ( '*' | column_ref { ',' column_ref } ) FROM name [ WHERE expr ]
column_ref   = name [ '.' name ]
```

- One statement per text, with at most one semicolon at the end and nothing after it.
- A type is written as a plain name in any letter case.
- A column may be empty (NULL) unless NOT NULL is written.
- An unknown type gives unknown type 'X' at position N.
- A first word that is not a statement word gives unknown statement 'X' at position N.
- An INSERT without a column list means all columns in table order.
- The parser accepts NOT NULL in ALTER TABLE ... ADD COLUMN; the catalog refuses it later.
- SELECT takes only * or plain column names, optionally with a table qualifier as in u.name. The FROM part takes one table name without an alias.

## 6. Expressions

```
expr      = or_expr
or_expr   = and_expr { OR and_expr }
and_expr  = cmp_expr { AND cmp_expr }
cmp_expr  = primary { ( '=' | '<>' | '<' | '<=' | '>' | '>=' ) primary | IS [ NOT ] NULL }
primary   = integer | string | TRUE | FALSE | NULL | column_ref | '(' expr ')'
```

| Level | Operators (loosest to tightest) |
|---|---|
| 1 | OR |
| 2 | AND |
| 3 | comparisons and IS [NOT] NULL (read from left to right) |
| 4 | brackets, literals, columns |

- `a OR b AND c` means `a OR (b AND c)`.
- A chain of the same operator is read from the left, so `a AND b AND c` means `(a AND b) AND c`.
- Brackets override the order.
- IS NULL and the comparisons are read from left to right at the same level, so `a = 1 IS NULL` means `(a = 1) IS NULL`.
- Brackets may be nested at most 100 deep, else the error is expression nested too deeply.
- There is no NOT in front of an expression (only IS NOT NULL), no arithmetic and no functions.

## 7. Errors

| Input | Error message | Test |
|---|---|---|
| `SELET name FROM users` | unknown statement 'SELET' at position 1 | DdlParserTest.unknownStatementStarts |
| `SELECT name users` | expected FROM at position 13 | DmlParserTest.selectErrors |
| `CREATE TABLE users (id FOO)` | unknown type 'FOO' at position 24 | DdlParserTest.exactErrors |
| `SELECT name FROM users WHERE` | unexpected end of input at position 29 | DmlParserTest.selectErrors |
| `SELECT 'abc` | unterminated string at position 8 | LexerTest.unterminatedString |
| `SELECT #` | unexpected character '#' at position 8 | LexerTest.unexpectedCharacters |

## 8. Out of scope

lusql does NOT parse the following. Each one is deliberately not supported:

- aliases and JOIN (planned for Phase 8, not built yet)
- CREATE INDEX and DROP INDEX (Phase 9)
- ORDER BY, GROUP BY, LIMIT
- aggregate functions and other functions
- subqueries
- DISTINCT
- arithmetic (+ - * /)
- NOT in front of an expression
- BETWEEN, IN, LIKE
- the operator !=
- comments
- quoted names
- decimal numbers
- PRIMARY KEY and other column constraints
- more than one statement per text
- transactions

Known limits:

- The tokenizer turns a word into upper case with the computer's default language settings. On a computer set to Turkish, a lower-case i inside a keyword such as insert might not be recognised. This is not fixed and has been reported.
- Syntax tree nodes do not keep source positions; only error messages do.

## 9. Which test backs which form

| Form | Test (class.method) |
|---|---|
| keywords in any case and names keep their case | LexerTest.caseHandling |
| words that look like keywords are names (order, selected) | LexerTest.lookAlikesAreIdentifiers |
| type names are names | LexerTest.typeNamesAreIdentifiers |
| the reserved word list | LexerTest.reservedWords |
| integers and negative integers | LexerTest.integers |
| integer out of range | LexerTest.integerOutOfRange |
| strings and the doubled-quote escape | LexerTest.strings |
| unterminated string | LexerTest.unterminatedString |
| TRUE, FALSE, NULL | LexerTest.booleansAndNulls |
| the six comparison operators | LexerTest.allOperators |
| the punctuation | LexerTest.punctuation |
| white space and positions | LexerTest.whitespace |
| unexpected characters | LexerTest.unexpectedCharacters |
| literals | ExpressionParserTest.literals |
| columns and qualified columns | ExpressionParserTest.columns |
| comparisons | ExpressionParserTest.comparisons |
| AND and OR | ExpressionParserTest.andOr |
| order of operations | ExpressionParserTest.precedence |
| chains read from the left | ExpressionParserTest.leftAssociativity |
| brackets | ExpressionParserTest.parentheses |
| IS [NOT] NULL | ExpressionParserTest.isNull |
| nesting limit | ExpressionParserTest.nestingLimit |
| expression errors | ExpressionParserTest.syntaxErrors |
| CREATE TABLE | DdlParserTest.createTableBasic |
| NOT NULL in a column | DdlParserTest.notNullColumn |
| the four types in any case | DdlParserTest.allTypesAnyCase |
| lower-case keywords and line breaks | DdlParserTest.lowerCaseKeywordsAndWhitespace |
| duplicate column names are not checked by the parser | DdlParserTest.duplicateColumnsAreNotChecked |
| DROP TABLE [IF EXISTS] | DdlParserTest.dropTable |
| ALTER TABLE ADD COLUMN | DdlParserTest.alterAddColumn |
| unknown statement | DdlParserTest.unknownStatementStarts |
| text after a statement | DdlParserTest.textAfterStatement |
| INSERT without a column list | DmlParserTest.insertSimple |
| INSERT with columns and several rows | DmlParserTest.insertColumnsAndManyRows |
| UPDATE | DmlParserTest.updateCases |
| DELETE | DmlParserTest.deleteCases |
| SELECT | DmlParserTest.selectCases |
| second statement is an error | DmlParserTest.secondStatementIsError |
| errors of SELECT | DmlParserTest.selectErrors |
| errors of INSERT | DmlParserTest.insertErrors |
| errors of UPDATE and DELETE | DmlParserTest.updateAndDeleteErrors |

Every test above is in the folder src/test/java/com/algebra/lusql/ (lexer/ for LexerTest, parser/ for the others) and all of them can be run with the gradle arguments :cleanTest :test --tests com.algebra.lusql.lexer.* --tests com.algebra.lusql.parser.* --no-daemon
