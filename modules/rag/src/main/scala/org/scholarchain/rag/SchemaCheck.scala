package org.scholarchain.rag

/** A small JSON Schema checker for the subset the runtime schemas use: `type` (one name or a list),
  * `enum`, `const`, `required`, `properties`, `additionalProperties` (false or a schema), `items`,
  * `anyOf`, `minItems`, `minLength`, `minimum`, `pattern`, and local `$ref` to `#/$defs/<name>`. It
  * validates every model output before use (phase-09 Q10, rag-engineer law 4).
  *
  * It reports only a path and a rule name for each problem, never the offending value, so an error
  * can be logged or sent back in a retry note without echoing model text.
  */
object SchemaCheck {

  def validate(schema: ujson.Value, value: ujson.Value): List[String] =
    check(schema, schema, value, "$")

  private def typeOk(t: String, v: ujson.Value): Boolean = t match {
    case "object"  => v.objOpt.isDefined
    case "array"   => v.arrOpt.isDefined
    case "string"  => v.strOpt.isDefined
    case "boolean" => v.boolOpt.isDefined
    case "null"    => v == ujson.Null
    case "number"  => v.numOpt.isDefined
    case "integer" => v.numOpt.exists(d => d == math.rint(d) && !d.isInfinite)
    case _         => false
  }

  private def resolve(root: ujson.Value, ref: String): Option[ujson.Value] =
    if (ref.startsWith("#/$defs/"))
      root.objOpt
        .flatMap(_.get("$defs"))
        .flatMap(_.objOpt)
        .flatMap(
          _.get(ref.stripPrefix("#/$defs/"))
        )
    else None

  private def check(
      root: ujson.Value,
      schema: ujson.Value,
      v: ujson.Value,
      path: String
  ): List[String] = {
    val s = schema.obj
    val errors = scala.collection.mutable.ListBuffer.empty[String]
    s.get("$ref").foreach { r =>
      resolve(root, r.str) match {
        case Some(target) => errors ++= check(root, target, v, path)
        case None         => errors += path + ": unresolved reference"
      }
    }
    s.get("anyOf").foreach { alts =>
      if (!alts.arr.exists(a => check(root, a, v, path).isEmpty))
        errors += path + ": no anyOf branch holds"
    }
    s.get("type").foreach { t =>
      val names = t match {
        case ujson.Str(one) => List(one)
        case a: ujson.Arr   => a.arr.toList.map(_.str)
        case _              => Nil
      }
      if (!names.exists(typeOk(_, v))) errors += path + ": wrong type"
    }
    s.get("const").foreach(c => if (c != v) errors += path + ": const differs")
    s.get("enum").foreach(e => if (!e.arr.contains(v)) errors += path + ": not an allowed value")
    s.get("pattern").foreach { p =>
      v.strOpt.foreach(x => if (!x.matches(p.str)) errors += path + ": pattern differs")
    }
    s.get("minLength").foreach { m =>
      v.strOpt.foreach(x => if (x.length < m.num) errors += path + ": too short")
    }
    s.get("minimum").foreach { m =>
      v.numOpt.foreach(x => if (x < m.num) errors += path + ": below minimum")
    }
    v.objOpt.foreach { o =>
      s.get("required")
        .foreach(_.arr.foreach { r =>
          if (!o.contains(r.str)) errors += path + "." + r.str + ": missing"
        })
      val props = s.get("properties").map(_.obj).getOrElse(Map.empty[String, ujson.Value])
      o.foreach { case (k, x) =>
        props.get(k) match {
          case Some(sub) => errors ++= check(root, sub, x, path + "." + k)
          case None      =>
            s.get("additionalProperties") match {
              case Some(ujson.False)    => errors += path + "." + k + ": not allowed"
              case Some(sub: ujson.Obj) => errors ++= check(root, sub, x, path + "." + k)
              case _                    => ()
            }
        }
      }
    }
    v.arrOpt.foreach { a =>
      s.get("minItems").foreach(m => if (a.size < m.num) errors += path + ": too few items")
      s.get("items").foreach { it =>
        a.zipWithIndex.foreach { case (x, i) =>
          errors ++= check(root, it, x, path + "[" + i + "]")
        }
      }
    }
    errors.toList
  }
}
