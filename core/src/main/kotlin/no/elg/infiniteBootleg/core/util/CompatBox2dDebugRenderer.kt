package no.elg.infiniteBootleg.core.util

import com.badlogic.gdx.box2d.Box2d
import com.badlogic.gdx.box2d.enums.b2HexColor
import com.badlogic.gdx.box2d.structs.b2DebugDraw
import com.badlogic.gdx.box2d.structs.b2DebugDraw.DrawCircleFcn
import com.badlogic.gdx.box2d.structs.b2DebugDraw.DrawPointFcn
import com.badlogic.gdx.box2d.structs.b2DebugDraw.DrawPolygonFcn
import com.badlogic.gdx.box2d.structs.b2DebugDraw.DrawSegmentFcn
import com.badlogic.gdx.box2d.structs.b2DebugDraw.DrawSolidCapsuleFcn
import com.badlogic.gdx.box2d.structs.b2DebugDraw.DrawSolidCircleFcn
import com.badlogic.gdx.box2d.structs.b2DebugDraw.DrawSolidPolygonFcn
import com.badlogic.gdx.box2d.structs.b2DebugDraw.DrawStringFcn
import com.badlogic.gdx.box2d.structs.b2DebugDraw.DrawTransformFcn
import com.badlogic.gdx.box2d.structs.b2Rot
import com.badlogic.gdx.box2d.structs.b2Transform
import com.badlogic.gdx.box2d.structs.b2Vec2
import com.badlogic.gdx.box2d.structs.b2Vec2.b2Vec2Pointer
import com.badlogic.gdx.box2d.structs.b2WorldId
import com.badlogic.gdx.box2d.utils.Box2dUtils
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.jnigen.runtime.closure.Closure
import com.badlogic.gdx.jnigen.runtime.closure.ClosureObject
import com.badlogic.gdx.jnigen.runtime.closure.PointingPoolManager
import com.badlogic.gdx.jnigen.runtime.pointer.PointerDereferenceSupplier
import com.badlogic.gdx.jnigen.runtime.pointer.VoidPointer
import com.badlogic.gdx.jnigen.runtime.pointer.integer.BytePointer
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.utils.Disposable

class CompatBox2dDebugRenderer : Disposable {
  private val renderer: ShapeRenderer

  val b2DebugDraw: b2DebugDraw
  private val pointingPoolManager: PointingPoolManager

  init {
    pointingPoolManager = PointingPoolManager(5)
    pointingPoolManager.addPool<b2Vec2Pointer?>(
      PointerDereferenceSupplier { pointer: Long, freeOnGC: Boolean ->
        b2Vec2Pointer(
          pointer,
          freeOnGC
        )
      },
      5
    )
    pointingPoolManager.addPool<VoidPointer?>(
      PointerDereferenceSupplier { pointer: Long, freeOnGC: Boolean ->
        VoidPointer(
          pointer,
          freeOnGC
        )
      },
      5
    )
    pointingPoolManager.addPool<b2Transform?>(
      PointerDereferenceSupplier { pointer: Long, freeOnGC: Boolean ->
        b2Transform(
          pointer,
          freeOnGC
        )
      },
      5
    )
    pointingPoolManager.addPool<b2Vec2?>(
      PointerDereferenceSupplier { pointer: Long, freeOnGC: Boolean ->
        b2Vec2(
          pointer,
          freeOnGC
        )
      },
      5
    )
    pointingPoolManager.addPool<BytePointer?>(
      PointerDereferenceSupplier { pointer: Long, freeOnGC: Boolean ->
        BytePointer(
          pointer,
          freeOnGC
        )
      },
      5
    )

    renderer = CompatShapeRenderer()
    renderer.setAutoShapeType(true)
    b2DebugDraw = Box2d.b2DefaultDebugDraw()
    b2DebugDraw.DrawPolygonFcn(
      createPooledClosure<DrawPolygonFcn?>(
        DrawPolygonFcn { vertices: b2Vec2Pointer?, vertexCount: Int, color: b2HexColor?, context: VoidPointer? ->
          this.drawPolygon(
            vertices!!,
            vertexCount,
            color!!,
            context
          )
        }
      )
    )
    b2DebugDraw.DrawSolidPolygonFcn(
      createPooledClosure<DrawSolidPolygonFcn?>(
        DrawSolidPolygonFcn {
            transform: b2Transform?,
            vertices: b2Vec2Pointer?,
            vertexCount: Int,
            radius: Float,
            color: b2HexColor?,
            context: VoidPointer?
          ->
          this.drawSolidPolygon(
            transform!!,
            vertices!!,
            vertexCount,
            radius,
            color!!,
            context
          )
        }
      )
    )
    b2DebugDraw.DrawCircleFcn(
      createPooledClosure<DrawCircleFcn?>(
        DrawCircleFcn { center: b2Vec2?, radius: Float, color: b2HexColor?, context: VoidPointer? ->
          this.drawCircle(
            center!!,
            radius,
            color!!,
            context
          )
        }
      )
    )
    b2DebugDraw.DrawSolidCircleFcn(
      createPooledClosure<DrawSolidCircleFcn?>(
        DrawSolidCircleFcn {
            transform: b2Transform?,
            radius: Float,
            color: b2HexColor?,
            context: VoidPointer?
          ->
          this.drawSolidCircle(
            transform!!,
            radius,
            color!!,
            context
          )
        }
      )
    )
    b2DebugDraw.DrawSolidCapsuleFcn(
      createPooledClosure<DrawSolidCapsuleFcn?>(
        DrawSolidCapsuleFcn {
            p1: b2Vec2?,
            p2: b2Vec2?,
            radius: Float,
            color: b2HexColor?,
            context: VoidPointer?
          ->
          this.drawSolidCapsule(
            p1,
            p2,
            radius,
            color,
            context
          )
        }
      )
    )
    b2DebugDraw.DrawSegmentFcn(
      createPooledClosure<DrawSegmentFcn?>(
        DrawSegmentFcn { p1: b2Vec2?, p2: b2Vec2?, color: b2HexColor?, context: VoidPointer? ->
          this.drawSegment(
            p1!!,
            p2!!,
            color!!,
            context
          )
        }
      )
    )
    b2DebugDraw.DrawTransformFcn(
      createPooledClosure<DrawTransformFcn?>(
        DrawTransformFcn { transform: b2Transform?, context: VoidPointer? ->
          this.drawTransform(
            transform!!,
            context
          )
        }
      )
    )
    b2DebugDraw.DrawPointFcn(
      createPooledClosure<DrawPointFcn?>(
        DrawPointFcn { p: b2Vec2?, size: Float, color: b2HexColor?, context: VoidPointer? ->
          this.drawPoint(
            p!!,
            size,
            color!!,
            context
          )
        }
      )
    )
    b2DebugDraw.DrawStringFcn(
      createPooledClosure<DrawStringFcn?>(
        DrawStringFcn { p: b2Vec2?, s: BytePointer?, color: b2HexColor?, context: VoidPointer? ->
          this.drawString(
            p,
            s,
            color,
            context
          )
        }
      )
    )
  }

  private fun <T : Closure?> createPooledClosure(closure: T?): ClosureObject<T?> {
    val closureObject = ClosureObject.fromClosure<T?>(closure)
    closureObject.setPoolManager(pointingPoolManager)
    return closureObject
  }

  /** This assumes that the projection matrix has already been set.  */
  fun render(world: b2WorldId, projMatrix: Matrix4?) {
    renderer.setProjectionMatrix(projMatrix)
    renderer.begin()
    Box2d.b2World_Draw(world, b2DebugDraw.asPointer())
    renderer.end()
  }

  private fun drawPolygon(vertices: b2Vec2Pointer, vertexCount: Int, color: b2HexColor, context: VoidPointer?) {
    val verticesArray = FloatArray(vertexCount * 2)
    for (i in 0..<vertexCount) {
      vertices.asStackElement(i, TEMP_VEC_PTR)
      verticesArray[i * 2] = TEMP_VEC_PTR.x()
      verticesArray[i * 2 + 1] = TEMP_VEC_PTR.y()
    }
    renderer.set(Line)
    Box2dUtils.box2dColorToGDXColor(renderer.getColor(), color)
    renderer.polygon(verticesArray)
  }

  private fun drawSolidPolygon(
    transform: b2Transform,
    vertices: b2Vec2Pointer,
    vertexCount: Int,
    radius: Float,
    color: b2HexColor,
    context: VoidPointer?
  ) {
    val verticesArray = FloatArray(vertexCount * 2)

    for (i in 0..<vertexCount) {
      vertices.asStackElement(i, TEMP_VEC_PTR)

      val vx: Float = TEMP_VEC_PTR.x()
      val vy: Float = TEMP_VEC_PTR.y()

      transform.p(TEMP_VEC_PTR)
      val px: Float = TEMP_VEC_PTR.x()
      val py: Float = TEMP_VEC_PTR.y()

      transform.q(TEMP_ROT_PTR)
      val cos: Float = TEMP_ROT_PTR.c()
      val sin: Float = TEMP_ROT_PTR.s()

      val x = px + cos * vx - sin * vy
      val y = py + sin * vx + cos * vy

      verticesArray[i * 2] = x
      verticesArray[i * 2 + 1] = y
    }

    renderer.set(Filled)
    Box2dUtils.box2dColorToGDXColor(renderer.getColor(), color)

    for (i in 0..<vertexCount - 2) {
      renderer.triangle(
        verticesArray[0],
        verticesArray[1],
        verticesArray[i * 2 + 2],
        verticesArray[i * 2 + 3],
        verticesArray[i * 2 + 4],
        verticesArray[i * 2 + 5]
      )
    }
  }

  private fun drawCircle(center: b2Vec2, radius: Float, color: b2HexColor, context: VoidPointer?) {
    renderer.set(Line)
    Box2dUtils.box2dColorToGDXColor(renderer.getColor(), color)
    renderer.circle(center.x(), center.y(), radius)
  }

  private fun drawSolidCircle(transform: b2Transform, radius: Float, color: b2HexColor, context: VoidPointer?) {
    renderer.set(Filled)
    Box2dUtils.box2dColorToGDXColor(renderer.getColor(), color)
    transform.p(TEMP_VEC_PTR)
    renderer.circle(TEMP_VEC_PTR.x(), TEMP_VEC_PTR.y(), radius)
  }

  private fun drawSolidCapsule(
    p1: b2Vec2?,
    p2: b2Vec2?,
    radius: Float,
    color: b2HexColor?,
    context: VoidPointer?
  ) {
    // TODO: Implement
  }

  private fun drawSegment(p1: b2Vec2, p2: b2Vec2, color: b2HexColor, context: VoidPointer?) {
    renderer.set(Line)
    Box2dUtils.box2dColorToGDXColor(renderer.getColor(), color)
    renderer.line(p1.x(), p1.y(), p2.x(), p2.y())
  }

  private fun drawTransform(transform: b2Transform, context: VoidPointer?) {
    val axisScale = 0.4f

    transform.p(TEMP_VEC_PTR)
    transform.q(TEMP_ROT_PTR)
    val px: Float = TEMP_VEC_PTR.x()
    val py: Float = TEMP_VEC_PTR.y()
    val cos: Float = TEMP_ROT_PTR.c()
    val sin: Float = TEMP_ROT_PTR.s()

    renderer.set(Line)
    renderer.setColor(RED)
    renderer.line(
      px,
      py,
      px + axisScale * cos,
      py + axisScale * sin
    )

    renderer.setColor(GREEN)
    renderer.line(
      px,
      py,
      px - axisScale * sin,
      py + axisScale * cos
    )
  }

  private fun drawPoint(p: b2Vec2, size: Float, color: b2HexColor, context: VoidPointer?) {
    renderer.set(Filled)
    Box2dUtils.box2dColorToGDXColor(renderer.getColor(), color)
    renderer.circle(p.x(), p.y(), size)
  }

  private fun drawString(p: b2Vec2?, s: BytePointer?, color: b2HexColor?, context: VoidPointer?) {
    // TODO: Implement
  }

  override fun dispose() {
    renderer.dispose()
    b2DebugDraw.DrawPolygonFcn().free()
    b2DebugDraw.DrawSolidPolygonFcn().free()
    b2DebugDraw.DrawCircleFcn().free()
    b2DebugDraw.DrawSolidCircleFcn().free()
    b2DebugDraw.DrawSolidCapsuleFcn().free()
    b2DebugDraw.DrawSegmentFcn().free()
    b2DebugDraw.DrawTransformFcn().free()
    b2DebugDraw.DrawPointFcn().free()
    b2DebugDraw.DrawStringFcn().free()
  }

  companion object {
    private val TEMP_VEC_PTR = b2Vec2(0L, false)
    private val TEMP_ROT_PTR = b2Rot(0L, false)
  }
}
