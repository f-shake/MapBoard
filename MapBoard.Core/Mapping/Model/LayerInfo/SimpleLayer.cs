using CommunityToolkit.Mvvm.ComponentModel;
using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Model;
using System.Collections.Generic;

namespace MapBoard.Mapping.Model;

/// <summary>
/// 内存中的图层（不落库），B6 起去掉了 PropertyChanged.Fody。
/// </summary>
public class SimpleLayer : LayerInfo
{
    private GeometryType geometryType;
    private List<SimpleFeature> features = new List<SimpleFeature>();
    private SpatialReference spatialReference;

    public SimpleLayer(string name, GeometryType geometryType, IEnumerable<FieldInfo> fields, SpatialReference spatialReference)
    {
        Name = name;
        GeometryType = geometryType;
        Fields = [.. fields];
        SpatialReference = spatialReference;
    }

    public SimpleLayer(string name, GeometryType geometryType, IEnumerable<FieldInfo> fields, SpatialReference spatialReference, IEnumerable<SimpleFeature> features)
        : this(name, geometryType, fields, spatialReference)
    {
        Features = [.. features];
    }

    public GeometryType GeometryType
    {
        get => geometryType;
        set => SetProperty(ref geometryType, value);
    }

    public List<SimpleFeature> Features
    {
        get => features;
        set => SetProperty(ref features, value);
    }

    public SpatialReference SpatialReference
    {
        get => spatialReference;
        set => SetProperty(ref spatialReference, value);
    }
}
