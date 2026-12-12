#!/usr/bin/env python3
"""Safe arithmetic expression evaluator.

Only a whitelist of AST nodes is allowed; no eval() of arbitrary code.
"""

import ast
import math
import sys

MAX_POWER = 1000


def evaluate(node):
    if isinstance(node, ast.Constant):
        if isinstance(node.value, (int, float)) and not isinstance(node.value, bool):
            return node.value
        raise ValueError("only numbers are allowed")

    if isinstance(node, ast.BinOp):
        left = evaluate(node.left)
        right = evaluate(node.right)
        if isinstance(node.op, ast.Add):
            return left + right
        if isinstance(node.op, ast.Sub):
            return left - right
        if isinstance(node.op, ast.Mult):
            return left * right
        if isinstance(node.op, ast.Div):
            return left / right
        if isinstance(node.op, ast.FloorDiv):
            return left // right
        if isinstance(node.op, ast.Mod):
            return left % right
        if isinstance(node.op, ast.Pow):
            if abs(right) > MAX_POWER:
                raise ValueError("exponent too large")
            return left ** right
        raise ValueError("unsupported operator")

    if isinstance(node, ast.UnaryOp):
        value = evaluate(node.operand)
        if isinstance(node.op, ast.UAdd):
            return value
        if isinstance(node.op, ast.USub):
            return -value
        raise ValueError("unsupported unary operator")

    if isinstance(node, ast.Call):
        if not isinstance(node.func, ast.Name) or node.keywords:
            raise ValueError("only named functions are allowed")
        name = node.func.id
        functions = {
            "abs": abs,
            "round": round,
            "sqrt": math.sqrt,
            "sin": math.sin,
            "cos": math.cos,
            "tan": math.tan,
            "log": math.log,
            "log10": math.log10,
            "exp": math.exp,
            "floor": math.floor,
            "ceil": math.ceil,
            "factorial": math.factorial,
        }
        if name not in functions:
            raise ValueError("unknown function: " + name)
        args = [evaluate(arg) for arg in node.args]
        return functions[name](*args)

    if isinstance(node, ast.Name):
        constants = {"pi": math.pi, "e": math.e, "tau": math.tau}
        if node.id in constants:
            return constants[node.id]
        raise ValueError("unknown constant: " + node.id)

    raise ValueError("unsupported expression")


def main():
    if len(sys.argv) < 2:
        print("usage: calc.py <expression>", file=sys.stderr)
        return 2

    expression = " ".join(sys.argv[1:]).strip()
    if not expression:
        print("empty expression", file=sys.stderr)
        return 2

    try:
        tree = ast.parse(expression, mode="eval")
        result = evaluate(tree.body)
    except ZeroDivisionError:
        print("division by zero", file=sys.stderr)
        return 2
    except Exception as exc:  # noqa: BLE001 - report to the agent
        print("invalid expression: %s" % exc, file=sys.stderr)
        return 2

    if isinstance(result, float) and result.is_integer():
        print(int(result))
    else:
        print(result)
    return 0


if __name__ == "__main__":
    sys.exit(main())
