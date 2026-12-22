package com.worldwalkergames.legacy.game.model;
public class Individual extends com.worldwalkergames.engine.Component {
    public com.badlogic.gdx.math.Vector2 facePosition = new com.badlogic.gdx.math.Vector2(0.5f, 0.75f);
    public boolean showBody = true;
    public long dataVersion, skinVersion;
    public com.badlogic.gdx.utils.Array<Layer> layers = new com.badlogic.gdx.utils.Array<>();
    public static class Layer {
        public String name;
        public com.badlogic.gdx.math.Vector2 origin;
        public com.worldwalkergames.render.FColor multiplyColor;
    }
}
